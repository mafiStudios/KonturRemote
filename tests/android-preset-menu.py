"""Standalone preset checks. Only for a disposable Android emulator in demo mode."""
import importlib.util
from pathlib import Path
import time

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


def check(model):
    smoke.tap('Попробовать демо · без процессора')
    smoke.tap(model)
    smoke.find('Демо-режим')
    if {'A8','C8','PA6','PA8','Отмена'} <= {n.get('text') for n in smoke.hierarchy().iter('node')}:
        smoke.tap(model)
    names = cells(model)
    label = next(t for t in names if t.startswith(('2 · ', '3 · ', '4 · '))
                 and 'Активен' not in t and '✓' not in t)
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
    smoke.tap(label)
    smoke.tap(rename)
    smoke.find('Переименовать')
    smoke.adb('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END', *(['KEYCODE_DEL'] * 32))
    smoke.adb('shell', 'input', 'text', 'DemoCheck')
    smoke.find('DemoCheck')
    smoke.tap('Переименовать')
    time.sleep(1)
    if f'{slot} · DemoCheck' not in cells(model):
        raise AssertionError('Rename did not persist')
    smoke.tap('Отмена' if model.startswith('PA') else 'Закрыть')
    smoke.tap('Выйти из демо', scroll=True)
    smoke.find('Попробовать демо · без процессора')
    print(model, 'preset menu OK', flush=True)


if __name__ == '__main__':
    if smoke.adb('shell', 'getprop', 'ro.kernel.qemu').strip() != b'1':
        raise RuntimeError('Emulator required')
    smoke.adb('shell', 'am', 'start', '-W', '-n', 'local.kontur.remote/.MainActivity')
    for model in ('A8', 'C8', 'PA6', 'PA8'):
        check(model)
