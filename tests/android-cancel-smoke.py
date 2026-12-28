"""Test only the Android emulator and a silent TCP peer on the CI runner."""
import importlib.util
import socket
import sys
import time
from pathlib import Path

spec = importlib.util.spec_from_file_location('smoke', Path(__file__).with_name('android-smoke.py'))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
adb = smoke.adb
package = 'local.kontur.remote'
if adb('shell', 'getprop', 'ro.kernel.qemu').strip() != b'1':
    raise SystemExit('Emulator only')

adb('shell', 'wm', 'size', '864x1728')
adb('shell', 'wm', 'density', '384')
adb('shell', 'wm', 'dismiss-keyguard', check=False)
adb('shell', 'input', 'keyevent', '82', check=False)
adb('shell', 'am', 'start', '-W', '-n', package+'/.MainActivity')
smoke.find('Подключиться')
smoke.tools_menu()
smoke.tap('Адрес процессора')
smoke.tap('IP-адрес процессора','content-desc')
adb('shell','input','keyevent','KEYCODE_MOVE_END',*(['KEYCODE_DEL']*16))
adb('shell','input','text','10.0.2.2')
if smoke.find('IP-адрес процессора','content-desc').get('text')!='10.0.2.2':
    raise AssertionError('Unexpected emulator address')
smoke.tap('Готово')
with socket.create_server(('127.0.0.1',7001)) as listener:
    restricted='--restricted' in sys.argv
    # Android can silently drop SYN packets under RESTRICT_LOCAL_NETWORK.
    # Wait through initial and fallback attempts, including the final UI update.
    listener.settimeout(35 if restricted else 12)
    start=time.monotonic()
    smoke.tap('Подключиться')
    try:
        conn,_=listener.accept()
    except TimeoutError:
        visible=[n.get('text') for n in smoke.hierarchy().iter('node') if n.get('text')]
        print(visible)
        if restricted and any('Настройки недоступны' in t and 'локальной сети' in t for t in visible):
            print('Android 16 restricted network: no TCP connection and visible error')
            sys.exit(0)
        raise
    if restricted:
        print('Android 16 emulator still routes the special host alias under opt-in; denial not reproduced')
    with conn:
        conn.settimeout(4)
        header=conn.recv(32,socket.MSG_WAITALL)
        if len(header)!=32 or header[1]!=0x30:
            raise AssertionError('Expected identification only')
        # Force the fallback before testing cancellation. A slow UI dump can
        # otherwise outlive the 2500 ms initial identification deadline.
    fallback,_=listener.accept()
    with fallback:
        fallback.settimeout(4)
        header=fallback.recv(32,socket.MSG_WAITALL)
        if len(header)!=32 or header[1]!=0x30:
            raise AssertionError('Expected fallback identification')
        print('Fallback identification received before cancellation')
        smoke.tap('Отменить подключение')
        if fallback.recv(32):
            raise AssertionError('Unexpected command after cancellation')
    smoke.find('Подключение отменено.')
    adb('shell','input','keyevent','KEYCODE_HOME')
    adb('shell','am','start','-W','-n',package+'/.MainActivity')
    smoke.find('Подключиться')
    listener.settimeout(2)
    try:
        extra,_=listener.accept()
    except TimeoutError:
        print('Cancellation, socket close, background and return OK', round(time.monotonic()-start,2))
    else:
        extra.close()
        raise AssertionError('Connection restarted without user action')
