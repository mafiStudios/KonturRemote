"""Standalone preset checks. Only for a disposable Android emulator in demo mode."""
import importlib.util
from pathlib import Path
import time
import os

spec = importlib.util.spec_from_file_location('smoke', Path(__file__).with_name('android-smoke.py'))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def cells(model):
    smoke.find('Демо-режим')
    smoke.tap('Пресеты: сохранённые настройки звука', 'content-desc', scroll=True)
    if model.startswith('PA'):
        smoke.tap('Выбрать пресет')
    smoke.find('Пресеты · Демо')
    return [n.get('text', '') for n in smoke.hierarchy().iter('node')]


def export_asw(model, label):
    smoke.tap(label)
    smoke.tap('Сохранить пресет из ячейки [2] в файл')
    button = smoke.find('Save')
    if 'documentsui' not in button.get('package', '').lower():
        raise AssertionError('Expected Android document picker')
    name = model+'-slot-2.asw'
    expected = (Path(os.environ['ASW_REFERENCE']) / name).read_bytes()
    smoke.tap('Save')
    smoke.find('Демо-режим')
    path = '/sdcard/Download/'+name
    for _ in range(20):
        data = smoke.adb('exec-out','cat',path,check=False)
        if len(data) >= len(expected):
            break
        time.sleep(.5)
    if data != expected:
        listing = smoke.adb('shell','ls','/sdcard/Download').decode()
        raise AssertionError((model,len(data),len(expected),listing))
    print(model, 'ASW exact match', len(data), flush=True)


def check(model):
    smoke.tap('Попробовать демо · без процессора')
    smoke.tap(model)
    smoke.find('Демо-режим')
    if {'A8','C8','PA6','PA8','Отмена'} <= {n.get('text') for n in smoke.hierarchy().iter('node')}:
        smoke.tap(model)
    names = cells(model)
    label = next(t for t in names if t.startswith(('2 · ', '3 · ', '4 · '))
                 and 'Активен' not in t and '✓' not in t)
    if os.environ.get('ASW_REFERENCE'):
        export_asw(model, next(n for n in names if n.startswith('2 · ')))
        smoke.tap('Выйти из демо',scroll=True)
        smoke.find('Попробовать демо · без процессора')
        return
    slot = label.split()[0]
    save = f'Сохранить текущий пресет в ячейку [{slot}]'
    rename = f'Переименовать пресет из ячейки [{slot}]'
    smoke.tap(label)
    smoke.find(f'Вызвать пресет из ячейки [{slot}]')
    smoke.find(f'Сохранить пресет из ячейки [{slot}] в файл')
    smoke.find(rename)
    smoke.tap(save)
    smoke.find('Сохранить')
    smoke.tap('Отмена')
    if label not in cells(model):
        raise AssertionError('Cancelled save changed cell name')
    for action, button, title in [(rename, 'Переименовать', 'DemoCheck'), (save, 'Сохранить', 'DemoSave')]:
        smoke.tap(label)
        smoke.tap(action)
        smoke.find(button)
        field = smoke.find('android.widget.EditText', 'class')
        smoke.adb('shell', 'input', 'tap', *map(str, smoke.bounds(field)))
        smoke.adb('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END', *(['KEYCODE_DEL'] * 32))
        smoke.adb('shell', 'input', 'text', title)
        smoke.find(title)
        smoke.tap(button)
        time.sleep(1)
        label = f'{slot} · {title}'
        result = cells(model)
        if label not in result:
            raise AssertionError((model, label, result))
    smoke.tap('Отмена' if model.startswith('PA') else 'Закрыть')
    smoke.tap('Выйти из демо', scroll=True)
    smoke.find('Попробовать демо · без процессора')
    print(model, 'preset menu OK', flush=True)


if __name__ == '__main__':
    if smoke.adb('shell', 'getprop', 'ro.kernel.qemu').strip() != b'1':
        raise RuntimeError('Emulator required')
    smoke.adb('shell', 'wm', 'size', '864x1728')
    smoke.adb('shell', 'wm', 'density', '384')
    smoke.adb('shell', 'wm', 'dismiss-keyguard', check=False)
    smoke.adb('shell', 'input', 'keyevent', '82')
    smoke.adb('shell', 'am', 'start', '-W', '-n', 'local.kontur.remote/.MainActivity')
    for model in ('A8', 'C8', 'PA6', 'PA8'):
        try:
            check(model)
        except Exception:
            print([n.get('text') for n in smoke.hierarchy().iter('node') if n.get('text')])
            raise
