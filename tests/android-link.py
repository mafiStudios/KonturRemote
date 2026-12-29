"""Quick links on a fresh offline Android 15 emulator."""
import importlib.util
import os
import time
from pathlib import Path

spec = importlib.util.spec_from_file_location('compat', Path(__file__).with_name('android-compat-smoke.py'))
compat = importlib.util.module_from_spec(spec)
spec.loader.exec_module(compat)
ui = compat.smoke
shots = Path(os.environ['RUNNER_TEMP']) / 'link-screens'


def muted():
    screen = list(ui.hierarchy().iter('node'))
    states = []
    for c in (1, 2):
        desc = next(n.get('content-desc') for n in screen
                    if n.get('content-desc', '').startswith(f'Выход {c}. Звук'))
        states.append('выключен' in desc)
    return states


def run(wide):
    device = 'landscape' if wide else 'phone'
    ui.adb('shell','am','force-stop','local.kontur.remote')
    ui.adb('shell','wm','size','600x1024' if wide else '864x1728')
    ui.adb('shell','wm','density','160' if wide else '384')
    compat.rotate_display(int(wide), (1024,600) if wide else (864,1728))
    ui.adb('shell','wm','dismiss-keyguard',check=False)
    ui.adb('shell','input','keyevent','82')
    ui.adb('shell','am','start','-W','-n','local.kontur.remote/.MainActivity')
    ui.tap('Попробовать демо · без процессора')
    ui.tap('PA8')
    ui.find('Демо-режим')
    if {'A8','C8','PA6','PA8','Отмена'} <= {n.get('text') for n in ui.hierarchy().iter('node')}:
        ui.tap('PA8')
    ui.tap('Настроить каналы  ›',scroll=True)
    ui.tap('Выходы')
    ui.find('Синхронизация')
    ui.find('Выход 2')
    before = muted()
    ui.tap('Линк','content-desc')
    for c in (1,2):
        ui.tap(f'Выход {c} · Г1','content-desc')
        ui.find(f'Выход {c} · Г1')
    if before != muted():
        raise AssertionError('Assigning a group changed Mute')
    ui.screenshot(shots,device+'-open')
    ui.tap('Линк','content-desc')
    ui.find('Выход 2 · Г1')
    if any(n.get('text') == 'Г1' for n in ui.hierarchy().iter('node')):
        raise AssertionError('Link controls not hidden')
    ui.screenshot(shots,device+'-closed')
    button = next(n.get('content-desc') for n in ui.hierarchy().iter('node')
                  if n.get('content-desc','').startswith('Выход 1. Звук'))
    ui.tap(button,'content-desc')
    time.sleep(1)
    if muted() != [not before[0]]*2:
        raise AssertionError('Hidden group did not apply Mute')
    ui.tap('Линк','content-desc')
    ui.tap('Выход 2 · Г2','content-desc')
    ui.find('Выход 2 · Г2')
    ui.tap('Выход 2 · Г2','content-desc')
    ui.find('Выход 2')
    print(device, 'group assignment, hidden link, Mute and detach OK',flush=True)


if ui.adb('shell','getprop','ro.kernel.qemu').strip() != b'1':
    raise RuntimeError('Emulator required')
for wide in (False, True):
    try:
        run(wide)
    except Exception:
        ui.screenshot(shots,'failure')
        print([n.get('text') for n in ui.hierarchy().iter('node') if n.get('text')])
        raise
