"""First-run choice on a fresh, disposable emulator. No access to private app data."""
import importlib.util
import os
from pathlib import Path
import time

spec = importlib.util.spec_from_file_location('smoke',Path(__file__).with_name('android-smoke.py'))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
adb=smoke.adb
if adb('shell','getprop','ro.kernel.qemu').strip()!=b'1':
    raise RuntimeError('Emulator only')
package='local.kontur.remote'
out=Path(os.environ['RUNNER_TEMP'])/'kontur-compat-ui'/os.environ['ANDROID_API']
def start():
    adb('shell','am','start','-W','-n',package+'/.MainActivity')
adb('shell','wm','dismiss-keyguard',check=False)
adb('shell','input','keyevent','82',check=False)
start()
try:
    smoke.find('Какую тему включить?')
    default='По умолчанию · как на телефоне'
    labels=[n.get('text','') for n in smoke.hierarchy().iter('node') if n.get('checkable')=='true']
    if labels[:3]!=[default,'Светлая','Тёмная'] or len(labels)!=4 or not labels[3].startswith('Сезонная'):
        raise AssertionError(labels)
    assert smoke.find(default).get('checked')=='true'
    smoke.screenshot(out,'first-choice')
    adb('shell','input','keyevent','KEYCODE_BACK')
    smoke.tap(default)
    smoke.find('Подключиться')
    if os.environ['ANDROID_API']=='33':
        for night in ('yes','no'):
            adb('shell','cmd','uimode','night',night)
            time.sleep(1)
            smoke.find('Подключиться')
            smoke.screenshot(out,'system-night-'+night)
    adb('shell','am','force-stop',package)
    start()
    smoke.find('Подключиться')
    print('Theme prompt order, default and restart OK')
except Exception:
    smoke.screenshot(out,'theme-failure')
    raise
finally:
    adb('shell','am','force-stop',package)
