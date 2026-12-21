"""Synthetic PA devices for APK integration tests. No physical device connection."""
import base64
import io
import socketserver
import struct
import threading
import zlib

# Only record headers and register addresses, no device/user settings.
MAP = {
    6: 'eJxF0ssrxFEYxvHn/c2c80MuMyTZjBU2kiRpFrMQY1CyopSN+/1uZlyykNu4pBQ7GwtN/gJRysrOQq5jZ+EfIAtJepyas32+n1Pv4sBTlDqs8EPKG3yQ8h5UeAF5ADznClCQS7ZGtl5Usj3adsIWZutDFduTbQm2JrZ+VLM92zbFFvFByo5Rw3afboiyNfPdAGrZXmzbZ2tlG0QdW8q2JFsL2xCCbK+2XfshZYptGPVmSnHK5DSCBjN9cMrhNIqwOTSbk5/TGCJmKuVUzGkcbWYKcSrkNIF2M3Xymj1Ok26GF3CWgAKfAvLgLAvUiFpxkQvIO+Eu4ZSrCRctvBGoA3Vq4CfhDuG06yVcSENPvkBdqNt/6DiE24QzrkMYt7BboN7Ul4E+wgThrAvCmIVJgc7SAQMDhFuEc/qXMGrhh0BX67CB//9ok3Be/xDOp6E3JNBdesLAIOEGYVR/E85ZmBDoVX1kYIRwnTDmZhHOWngv0Gf6ysAOwjXCuJtNOJOGqkSg7/S7gX1/bkxWBw==',
    8: 'eJxFzrtL1WEcx/HP91ye5yHi9NO0y9CgUOomIRIiQg0RIg3RVCDR5NLNxKGlJRpKK8/xetTTDVq6QHazDIKghv6ASiubc2ispoh3D5xn/bxfX/gqv321VG6QtZ/KZO1X1VmQbFXKLxelouwN7TRtTHtpa6ndo52hjauL9iW1cdpZ2jV1076mNkI7l8naHmof7XO96QJtmLvr6qF9S61CG6HdUC9tPbUHtPO0CfXRvqf2rkHW1kwr62Cc1pl2MlV0KE6/mXYxTao/PpoxtTBNaSBOHUwdTNM6EqcDTLuZZnQ0Tsf55jXTbNhRkHKL0tasKG1RrmZyra7bqyTZBnAFOBe2ARcS/GFy/W4wwj/AV8BqaALO12G+y+SG3eX/MOeAL4HzoRFYTfCiyVXdowibgMvAhZAB5xL8YHJv3ccIW4EvgIuhBJytw0KzyW24vxF2Ap8Da2EzcCbBEybf6PdE2Ad8BrwZNgGnE7xv8j3+cIQDwKfAWyEApxL8ZfIn/WiEx4BPgLeDA07WYXG/yV/xtQiHgEvAO6EArCQ4ZvJL/n2El4CPgXdDDlhO8JPJr/mfEY7+A2E2Zt4=',
}


def state(model):
    outputs = model + 4
    identity = bytearray(128)
    struct.pack_into('<IIIIII', identity, 4, 100000+model, 37, 16,
                     40020101 if model == 6 else 40010101, 0, 400201008 if model == 6 else 400101008)
    identity[30:46] = f'Kontur Audio PA{model}'.encode()
    identity[66] = (14 + outputs)*4
    identity[95] = 2
    raw = bytearray(15029 if model == 6 else 17121)
    tags = io.BytesIO(zlib.decompress(base64.b64decode(MAP[model])))
    raw[32:38] = tags.read(6)
    for i in range(14+outputs):
        p = 147+323*i if i<8 else 2731+310*(i-8) if i<14 else 4609+1044*(i-14)
        name = f'Test {i+1}'.encode()
        raw[p-44:p-44+len(name)] = name
        raw[p-10:p-5] = tags.read(5)
        raw[p:p+5] = tags.read(5)
        raw[p-5] = raw[p+5] = 1
        digital = 8 <= i < 14
        end = p+(18 if digital else 16)
        raw[p+9:end] = tags.read(end-p-9)
        if not digital:
            raw[p+20:p+31] = tags.read(11)
        first = p+(18 if digital else 31)
        address = int.from_bytes(raw[first-2:first], 'big')
        for band in range(5 if i<14 else 15):
            offset = first+48*band
            struct.pack_into('>H',raw,offset-2,address+5*band)
            raw[offset+8] = 1
            struct.pack_into('>ddd',raw,offset+22,100.+100*band,1.,0.)
        if i>=14:
            raw[p+749:p+753] = tags.read(4)
            raw[p+844:p+846] = tags.read(2)
            raw[p+937:p+944] = tags.read(7)
            for pos,hz in ((p+753,100.),(p+846,8000.)):
                for j in range(4):
                    raw[pos+20*j+8] = 1
                struct.pack_into('>BBBd',raw,pos+80,1,0,2,hz)
    assert not tags.read()
    return bytes(identity), raw


def service(status,n,i):
    data = bytes([174,status,n%256,i])
    return data+bytes([sum(data)%256])


def crc(data):
    return struct.pack('<I',zlib.crc32(data))+data


class Peer(socketserver.StreamRequestHandler):
    def take(self,n):
        b = self.rfile.read(n)
        if len(b)!=n:
            raise EOFError
        return b

    def send_data(self,n,data):
        head = struct.pack('<I',len(data))
        self.wfile.write(service(5,n,0)+head+bytes([sum(head)%256])+crc(data[:498]))
        k = 0
        for offset in range(498,len(data),503):
            n += 1
            k = k+1 if k else 11
            ack = service(5,n,k)
            assert self.take(5)==ack
            self.wfile.write(ack+crc(data[offset:offset+503]))
        assert self.take(5)==service(7,n+1,k)
        self.wfile.write(service(7,n+1,0))

    def handle(self):
        s = self.server
        self.request.settimeout(20)
        while True:
            lead = self.rfile.read(1)
            if not lead:
                return
            cmd = lead+self.take(31)
            assert cmd[0]==123 and cmd[2:]==crc(cmd[6:])
            op,n = cmd[1],cmd[6]
            if op==0x30:
                self.wfile.write(s.identity)
            elif op==0x43:
                self.send_data(n,b''.join(x[:32] for x in s.slots.values()))
            elif op in (0x41,0x45):
                if op==0x45:
                    s.active=cmd[7]
                    s.data=s.slots[s.active].copy()
                    print('SELECT',s.active,flush=True)
                payload=s.slots[cmd[7]] if cmd[7] else s.data
                self.send_data(n,bytes([s.active,0])+payload)
                s.reads+=1
            elif op in (0x24,0x25):
                self.send_data(n,bytes(s.identity[66])+bytes([s.active])+bytes(28))
            elif op==0x20:
                offset,size=struct.unpack_from('<HH',cmd,8)
                value=cmd[15:15+size]
                kind,channel=cmd[15+size:17+size]
                assert size in (4,5) and offset+size<=len(s.data)
                base=offset
                delta=0
                if kind==7:
                    base=5553+(channel-128)*1044
                    delta=(offset-base)//4
                    assert 0<=delta<14 and offset==base+4*delta
                assert int.from_bytes(cmd[12:15],'big')==int.from_bytes(s.data[base-3:base],'big')+delta
                s.data[offset:offset+size]=value
                print('SCALAR',offset,kind,channel,value.hex(),flush=True)
                self.wfile.write(service(8,n,0))
            elif op==0x28:
                length=int.from_bytes(cmd[7:11],'little')
                assert length in (61,136)
                self.wfile.write(service(8,n,0))
                assert self.take(5)==service(6,n+1,11)
                packet=self.take(length+4)
                d=packet[4:]
                assert packet==crc(d)
                offset,count=struct.unpack_from('<HB',d)
                addr=int.from_bytes(s.data[offset-2:offset],'big')
                value=bytearray()
                for j in range(count):
                    k=5+30*j
                    assert int.from_bytes(d[k+22:k+26],'big')==addr+5*j
                    value+=d[k+2:k+22]
                value+=d[5+30*count:]
                s.data[offset:offset+len(value)]=value
                print('COEFF',offset,count,flush=True)
                self.wfile.write(service(7,n+1,11))
            else:
                raise AssertionError(hex(op))


class Server(socketserver.TCPServer):
    allow_reuse_address=True

    def __init__(self,model):
        super().__init__(('127.0.0.1',7001),Peer)
        self.identity,raw=state(model)
        self.slots={i:bytearray(f'Slot {i}'.encode().ljust(32,b'\0')+raw[32:]) for i in range(1,11)}
        self.active=1
        self.data=self.slots[1].copy()
        self.reads=0
        self.errors=[]
        threading.Thread(target=self.serve_forever,daemon=True).start()

    def handle_error(self,request,client_address):
        self.errors.append(client_address)
        super().handle_error(request,client_address)
