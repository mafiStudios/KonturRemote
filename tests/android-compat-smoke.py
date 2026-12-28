"""Offline app launch and core UI navigation on older Android versions."""
import importlib.util
import sys
import struct
import time
from pathlib import Path

spec = importlib.util.spec_from_file_location('kontur_smoke', Path(__file__).with_name('android-smoke.py'))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def check_master(model, expected):
    field = smoke.find('Ввести · Общая громкость', 'content-desc')
    actual = field.get('text', '').replace(',', '.')
    if actual != expected:
        raise AssertionError(f'{model}: expected master {expected}, got {actual!r}')


def rotate_display(rotation, expected_size):
    for _ in range(10):
        smoke.adb('shell', 'wm', 'user-rotation', 'lock', str(rotation))
        time.sleep(1)
        frame = smoke.adb('exec-out', 'screencap', '-p')
        if len(frame) >= 24 and struct.unpack_from('>2I', frame, 16) == expected_size:
            return
    raise AssertionError(f'Expected display size {expected_size} after rotation {rotation}')


def check_master_rotation(model, expected):
    check_master(model, expected)
    auto = smoke.adb('shell', 'settings', 'get', 'system', 'accelerometer_rotation').strip()
    try:
        rotate_display(1, (1728, 864))
        check_master(model, expected)
    finally:
        try:
            rotate_display(0, (864, 1728))
        finally:
            if auto == b'1':
                smoke.adb('shell', 'wm', 'user-rotation', 'free')
    check_master(model, expected)
    print(model, 'master retained through landscape and portrait:', expected, flush=True)


def check_remote(model, rotate=False):
    check_master(model, '+0.00 дБ')
    smoke.tap('Глобальный Mute', 'content-desc')
    smoke.find('Снять глобальный Mute', 'content-desc')
    smoke.tap('Снять глобальный Mute', 'content-desc')
    smoke.find('Глобальный Mute', 'content-desc')

    for action, expected in [('Убавить', '-1.00 дБ'), ('Прибавить', '+0.00 дБ')]:
        smoke.tap(f'{action} · Общая громкость', 'content-desc')
        if rotate and action == 'Убавить':
            check_master_rotation(model, expected)
        # Reopen to check the retained master offset, not the slider preview.
        smoke.tap('Назад', 'content-desc')
        smoke.tap('Пульт', scroll=True)
        check_master(model, expected)
        smoke.find('Глобальный Mute', 'content-desc')


def run(directory, landscape=False):
    smoke.adb('shell','am','force-stop','local.kontur.remote')
    smoke.adb('shell','wm','size','600x1024' if landscape else '864x1728')
    smoke.adb('shell','wm','density','160' if landscape else '384')
    api33_phone = not landscape and smoke.adb('shell', 'getprop', 'ro.build.version.sdk').strip() == b'33'
    if landscape:
        rotate_display(1, (1024, 600))
    smoke.adb('shell','wm','dismiss-keyguard',check=False)
    smoke.adb('shell','input','keyevent','82',check=False)
    smoke.adb('shell','am','start','-W','-n','local.kontur.remote/.MainActivity')
    smoke.find('Подключи Контур')
    smoke.find('Попробовать демо · без процессора')
    for model in ('A8','C8','PA6','PA8'):
        smoke.tap('Попробовать демо · без процессора')
        smoke.tap(model)
        # The picker and demo home have the same title. Only retry if
        # the picker is still open and the requested model is still visible.
        smoke.find('Демо-режим')
        labels = {n.get('text', '').casefold() for n in smoke.hierarchy().iter('node')}
        if {'a8','c8','pa6','pa8','отмена'}.issubset(labels):
            print('Picker still open, selecting', model, flush=True)
            smoke.tap(model)
            smoke.find('Демо-режим')
        smoke.tap('Пульт',scroll=True)
        smoke.find('Общая громкость','content-desc')
        smoke.find('Выходы сабвуфера','content-desc')
        check_remote(model, rotate=api33_phone and model == 'A8')
        smoke.screenshot(directory,f'{model}-remote')
        smoke.tap('Назад','content-desc')
        smoke.tap('Настроить каналы  ›',scroll=True)
        smoke.tap('Выходы')
        smoke.find('Выход 1')
        smoke.tap('Настройка · Выход 1','content-desc')
        smoke.find('Амплитудно-частотная характеристика','content-desc')
        smoke.scroll_to('Усиление, дБ')
        smoke.screenshot(directory,f'{model}-settings')
        smoke.tap('Назад','content-desc')
        smoke.tap('Микшер')
        smoke.find('Вход 1 · регулятор уровня маршрута','content-desc')
        smoke.screenshot(directory,f'{model}-mixer')
        if api33_phone:
            smoke.check_mixer_input()
            print(model, 'mixer drag, partial input and confirmation passed', flush=True)
        smoke.tap('Назад','content-desc')
        smoke.tap('Назад','content-desc')
        smoke.tap('Выйти из демо',scroll=True)
        if model in ('PA6', 'PA8'):
            smoke.find('Закрыть без сохранения изменений?')
            smoke.tap('Да')
        smoke.find('Попробовать демо · без процессора')
    print('Four offline demos: global Mute and master ±1 dB passed on Android '+smoke.adb('shell','getprop','ro.build.version.release').decode().strip())


if __name__=='__main__':
    out=Path(sys.argv[1])
    try:
        run(out,'--landscape' in sys.argv[2:])
    except Exception:
        smoke.screenshot(out,'failure')
        (out/'crash.txt').write_bytes(smoke.adb('logcat','-d','-b','crash',check=False))
        raise
