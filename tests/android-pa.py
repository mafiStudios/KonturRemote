"""Drive the real installed APK against an isolated loopback PA TCP peer."""
from pathlib import Path
import runpy
import struct
import sys
import time
from pa_network import Server

ui=runpy.run_path(str(Path(__file__).with_name('android-smoke.py')))
adb,find,tap,screen,rect,shot=(ui[k] for k in ('adb','find','tap','hierarchy','rectangle','screenshot'))
app='local.kontur.remote'
out=Path(sys.argv[1])
model=int(sys.argv[2])
wide=sys.argv[3]=='wide'
out.mkdir(parents=True,exist_ok=True)


def shell(*args):
    return adb('shell',*map(str,args))


def press(node):
    x,y=ui['bounds'](node)
    shell('input','tap',x,y)


def replace(text,index=0):
    field=[n for n in screen().iter('node') if n.get('class')=='android.widget.EditText'][index]
    press(field)
    shell('input','keyevent','KEYCODE_MOVE_END',*(['KEYCODE_DEL']*20))
    shell('input','text',text)
    if b'mInputShown=true' in shell('dumpsys','input_method'):
        shell('input','keyevent',4)


def pick(prefix,index=0):
    for _ in range(5):
        nodes=[n for n in screen().iter('node') if n.get('text','').casefold().startswith(prefix.casefold()) and rect(n)]
        if len(nodes)>index:
            press(nodes[index])
            return
        time.sleep(.4)
    raise AssertionError('missing '+prefix)


def last_item(value):
    for _ in range(4):
        root=screen()
        for node in root.iter('node'):
            r=rect(node)
            if node.get('text')==value and r and r[3]-r[1]>=50:
                press(node)
                return
        x1,y1,x2,y2=next(rect(n) for n in root.iter('node') if n.get('scrollable')=='true' and rect(n))
        shell('input','swipe',(x1+x2)//2,y2-25,(x1+x2)//2,y1+25,350)
    raise AssertionError(value)


def wait_for(check,label):
    for _ in range(100):
        if check():
            find('DSP')
            print('PASS',label,flush=True)
            return
        time.sleep(.12)
    raise AssertionError(label)


def start(first):
    shell('am','start','-W','-n',app+'/.MainActivity')
    find('Подключиться')
    if first:
        tap('Ещё')
        tap('Адрес процессора')
        find('Готово')
        replace('10.0.2.2')
        find('10.0.2.2')
        tap('Готово')
    tap('Подключиться')
    find('Выходы   '+str(model+4))
    tap('Локально ▾')
    tap('Управлять DSP')
    find('DSP')
    print('PASS startup, read and direct mode PA',model,flush=True)


def run(s):
    shell('wm','size','1080x2160')
    shell('wm','density','320')
    shell('settings','put','system','accelerometer_rotation',0)
    shell('settings','put','system','user_rotation',1 if wide else 0)
    shell('wm','dismiss-keyguard')
    for key in ('window_animation_scale','transition_animation_scale','animator_duration_scale'):
        shell('settings','put','global',key,'0')
    # Android Emulator routes 10.0.2.2 to the host loopback interface.
    # Use the normal Wi-Fi connection path. The APK rejects 127/8.
    shell('svc','wifi','enable')
    for _ in range(24):
        if b'inet 10.0.2.' in shell('ip','-4','addr','show','wlan0'):
            break
        time.sleep(1)
    print(shell('ip','-4','addr','show','wlan0').decode())
    start(True)
    shot(out,'channels')
    tap('Настройка')
    tap('Звук вкл')
    wait_for(lambda:s.data[4604]==0,'mute OUT1')
    tap('Звук выкл')
    wait_for(lambda:s.data[4604]==1,'unmute OUT1')
    tap('Фаза 0°')
    wait_for(lambda:s.data[4608]==1,'polarity')
    pick('Усиление ')
    find('В DSP')
    replace('2')
    tap('В DSP')
    wait_for(lambda:int.from_bytes(s.data[4614:4618],'big')>16777216,'gain')
    pick('Задержка ')
    find('В DSP')
    replace('3')
    tap('В DSP')
    wait_for(lambda:int.from_bytes(s.data[4625:4629],'big')==288,'delay')
    pick('ФВЧ ')
    tap('Включено')
    tap('В DSP')
    wait_for(lambda:s.data[5442]==0,'HPF')
    tap('2',scroll=True)
    find('В DSP')
    replace('250')
    tap('В DSP')
    wait_for(lambda:struct.unpack_from('>d',s.data,4710)[0]==250,'PEQ band 2')
    shot(out,'eq')
    tap('Назад','content-desc')
    tap('Микшер')
    pick('Выкл',1)
    wait_for(lambda:s.data[5557]==1,'mixer IN2 to OUT1')
    shot(out,'mixer')
    tap('Назад','content-desc')
    tap('Пульт')
    tap('Общая громкость')
    tap('В DSP')
    wait_for(lambda:all(0<int.from_bytes(s.data[x:x+4],'big')<16777216
                        for x in range(5658,4614+1044*(model+4),1044)),'group volume')
    tap('Пульт')
    pick('Источники')
    pick('IN 1 ·')
    tap('В DSP')
    wait_for(lambda:s.data[142]==0,'input mute')
    expected=bytes(s.data)
    tap('Сохранить')
    pick('2 ·')
    tap('На телефон')
    find('DSP')
    tap('Пресеты')
    pick('2 ·')
    tap('Да')
    wait_for(lambda:s.active==2 and s.data==s.slots[2],'preset switch')
    tap('Пресеты')
    last_item('Применить пресет с телефона…')
    pick('2 ·')
    tap('Да')
    wait_for(lambda:s.data[32:]==expected[32:],'local preset recall')
    prev=s.reads
    shell('am','force-stop',app)
    start(False)
    assert s.reads>prev and s.data[32:]==expected[32:] and not s.errors
    shot(out,'reconnected')
    assert b'FATAL EXCEPTION' not in adb('logcat','-b','crash','-d')
    print('PASS PA%d %s reconnect and full readback, reads=%d'%(model,sys.argv[3],s.reads),flush=True)


with Server(model) as server:
    try:
        run(server)
    except Exception:
        shot(out,'failed')
        (out/'crash.txt').write_bytes(adb('logcat','-b','crash','-d'))
        print((out/'crash.txt').read_text(errors='replace')[-2400:])
        try:
            visible=screen()
            print([n.get('text') or n.get('content-desc') for n in visible.iter('node') if n.get('text') or n.get('content-desc')][:70])
        except Exception:
            pass
        raise
    finally:
        shell('am','force-stop',app)
        server.shutdown()
