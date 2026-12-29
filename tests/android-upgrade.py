"""Verify an in-place debug update using an address set through the actual UI."""
import importlib.util
import sys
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
if sys.argv[1]=='verify':
    if smoke.find('IP-адрес процессора','content-desc').get('text')!='192.168.33.61':
        raise AssertionError('Saved address lost after upgrade')
    print('Upgrade retained saved DSP address')
    adb('shell','am','force-stop',package)
    sys.exit(0)
smoke.tap('IP-адрес процессора','content-desc')
adb('shell','input','keyevent','KEYCODE_MOVE_END',*(['KEYCODE_DEL']*16))
adb('shell','input','text','192.168.33.61')
if smoke.find('IP-адрес процессора','content-desc').get('text')!='192.168.33.61':
    raise AssertionError('Unexpected emulator address')
smoke.tap('Готово')
smoke.find('Подключиться')
adb('shell','am','force-stop',package)
