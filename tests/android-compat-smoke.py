"""Offline app launch and core UI navigation on older Android versions."""
import importlib.util
import os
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


def check_master_rotation(model, expected, directory=None, theme=None):
    check_master(model, expected)
    if directory:
        smoke.screenshot(directory, f'{model}-{theme}-portrait')
    auto = smoke.adb('shell', 'settings', 'get', 'system', 'accelerometer_rotation').strip()
    try:
        rotate_display(1, (1728, 864))
        check_master(model, expected)
        if directory:
            smoke.screenshot(directory, f'{model}-{theme}-landscape')
    finally:
        try:
            rotate_display(0, (864, 1728))
        finally:
            if auto == b'1':
                smoke.adb('shell', 'wm', 'user-rotation', 'free')
    check_master(model, expected)
    if directory:
        smoke.screenshot(directory, f'{model}-{theme}-return')
    print(model, 'master retained through landscape and portrait:', expected, flush=True)


def sample_frames(directory, theme):
    # Same emulator, demo, screen and master; record measurements, not pass/fail
    # thresholds. No instrumentation or shell access to private app files.
    package = 'local.kontur.remote'
    smoke.adb('shell', 'dumpsys', 'gfxinfo', package, 'reset')
    (directory/f'{theme}-memory-before.txt').write_bytes(smoke.adb('shell','dumpsys','meminfo',package))
    time.sleep(30)
    (directory/f'{theme}-memory-after.txt').write_bytes(smoke.adb('shell','dumpsys','meminfo',package))
    (directory/f'{theme}-frames.txt').write_bytes(smoke.adb('shell','dumpsys','gfxinfo',package,'framestats'))


def check_appearances(model, expected, directory):
    for theme, label in [('light','Светлое'),('dark','Тёмное'),('season',None)]:
        smoke.tap('Назад','content-desc')
        smoke.tools_menu()
        smoke.tap('Оформление')
        smoke.find('Светлое')
        if label is None:
            options = [n.get('text') for n in smoke.hierarchy().iter('node')
                       if n.get('text','').startswith('Сезонная')]
            if len(options) != 1:
                raise AssertionError(('Seasonal option',options))
            label = options[0]
        smoke.tap(label)
        smoke.find('Демо-режим')
        smoke.tap('Пульт',scroll=True)
        check_master_rotation(model,expected,directory,theme)
        if model == 'A8' and theme != 'light':
            sample_frames(directory,theme)
        if theme == 'season':
            smoke.adb('shell','input','keyevent','KEYCODE_HOME')
            time.sleep(1)
            smoke.adb('shell','am','start','-W','--activity-single-top','-n','local.kontur.remote/.MainActivity')
            check_master(model,expected)
            smoke.screenshot(directory,model+'-season-resumed')


def check_remote(model, rotate=False, themes=None):
    check_master(model, '+0.00 дБ')
    if themes and model == 'A8':
        button = smoke.find('Следующий трек', 'content-desc')
        x,y = smoke.bounds(button)
        smoke.adb('shell', '; '.join([f'input tap {x} {y}']*10))
        smoke.find('Blue Hour')
        if smoke.rectangle(button) != smoke.rectangle(smoke.find('Следующий трек','content-desc')):
            raise AssertionError('Player moved during rapid taps')
        check_master(model, '+0.00 дБ')
        print('Ten player taps, stable layout and volume')
        x,y = smoke.bounds(smoke.find('Общая громкость','content-desc'))
        smoke.adb('shell', f'input motionevent DOWN {x} {y}; input motionevent MOVE {x} {y+65}; input motionevent CANCEL {x} {y+65}')
        check_master(model, '+0.00 дБ')
        print('Master after cancellation unchanged')
    smoke.tap('Глобальный Mute', 'content-desc')
    smoke.find('Снять глобальный Mute', 'content-desc')
    smoke.tap('Снять глобальный Mute', 'content-desc')
    smoke.find('Глобальный Mute', 'content-desc')

    for action, expected in [('Убавить', '-1.00 дБ'), ('Прибавить', '+0.00 дБ')]:
        smoke.tap(f'{action} · Общая громкость', 'content-desc')
        if rotate and action == 'Убавить':
            check_master_rotation(model, expected)
        if themes and action == 'Убавить':
            check_appearances(model, expected, themes)
        # Reopen to check the retained master offset, not the slider preview.
        smoke.tap('Назад', 'content-desc')
        smoke.tap('Пульт', scroll=True)
        check_master(model, expected)
        smoke.find('Глобальный Mute', 'content-desc')


def calendar_screens(directory):
    # Only the disposable API 35 emulator, after functional tests have finished.
    # No test-only date override or extra season picker is shipped in the APK.
    import datetime
    if smoke.adb('shell','getprop','ro.kernel.qemu').strip()!=b'1':
        raise RuntimeError('Disposable emulator required')
    def millis(month):
        dt=datetime.datetime(2028,month,15 if month!=12 else 28,12,tzinfo=datetime.timezone.utc)
        return str(int(dt.timestamp()*1000))
    old=smoke.adb('shell','settings','get','global','auto_time').strip().decode()
    before=int(smoke.adb('shell','date','+%s'))
    oldscale=smoke.adb('shell','settings','get','global','animator_duration_scale').strip().decode()
    try:
        smoke.adb('shell','settings','put','global','auto_time','0')
        for month,season in [(2,'Зима'),(4,'Весна'),(7,'Лето'),(10,'Осень'),(12,'Новый год')]:
            smoke.adb('shell','cmd','alarm','set-time',millis(month),check=False)
            if abs(int(smoke.adb('shell','date','+%s'))-int(millis(month))//1000)>60:
                print('Calendar screenshots unavailable: emulator clock is read-only',flush=True)
                return
            smoke.tools_menu()
            smoke.tap('Оформление')
            entry=smoke.find('Сезонная · '+season)
            if entry.get('checked')!='true':
                raise AssertionError('Seasonal preference lost')
            smoke.tap('Закрыть')
            time.sleep(.5)
            smoke.screenshot(directory,'season-'+str(month))
        smoke.adb('shell','settings','put','global','animator_duration_scale','0')
        smoke.tools_menu()
        smoke.adb('shell','input','keyevent','KEYCODE_BACK')
        time.sleep(.6)
        smoke.screenshot(directory,'static-holiday')
    finally:
        smoke.adb('shell','cmd','alarm','set-time',str(before*1000),check=False)
        for key,value in [('auto_time',old),('animator_duration_scale',oldscale)]:
            if value=='null':
                smoke.adb('shell','settings','delete','global',key)
            else:
                smoke.adb('shell','settings','put','global',key,value)


def run(directory, landscape=False):
    smoke.adb('shell','am','force-stop','local.kontur.remote')
    smoke.adb('shell','wm','size','600x1024' if landscape else '864x1728')
    smoke.adb('shell','wm','density','160' if landscape else '384')
    api = smoke.adb('shell', 'getprop', 'ro.build.version.sdk').strip()
    api33_phone = not landscape and api == b'33'
    rc35 = os.environ.get('RC180') == '1' and api == b'35'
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
        themes = directory if rc35 and not landscape and model in ('A8','PA8') else None
        check_remote(model, rotate=api33_phone and model == 'A8', themes=themes)
        smoke.screenshot(directory,f'{model}-remote')
        smoke.tap('Назад','content-desc')
        smoke.tap('Настроить каналы  ›',scroll=True)
        smoke.tap('Выходы')
        smoke.find('Выход 1')
        smoke.tap('Настройка · Выход 1','content-desc')
        smoke.find('Амплитудно-частотная характеристика','content-desc')
        smoke.scroll_to('Усиление, дБ')
        smoke.screenshot(directory,f'{model}-settings')
        if rc35 and (model=='A8' and not landscape or model=='PA8' and landscape):
            # Full controls are 36 px high on the 160 dpi head unit.
            def eq_tap(label,prop='text',down=True):
                node=smoke.scroll_to(label,prop,down=down,min_height=30 if landscape else 45)
                smoke.adb('shell','input','tap',*map(str,smoke.bounds(node)))
            eq_tap('Полоса включена','content-desc')
            smoke.find('Полоса выключена','content-desc')
            eq_tap('Выключить EQ',down=False)
            smoke.find('Включить EQ')
            smoke.tap('Включить EQ')
            smoke.find('Выключить EQ')
            smoke.scroll_to('Полоса выключена','content-desc',min_height=30 if landscape else 45)
            smoke.screenshot(directory,model+'-eq-restore')
            smoke.tap('Полоса выключена','content-desc')
            smoke.find('Полоса включена','content-desc')
            print(model,'EQ restored with first band still bypassed',flush=True)
        smoke.tap('Назад','content-desc')
        smoke.tap('Микшер')
        smoke.find('Вход 1 · регулятор уровня маршрута','content-desc')
        smoke.screenshot(directory,f'{model}-mixer')
        if api33_phone or rc35 and model == 'PA8':
            smoke.check_mixer_input()
            print(model, 'mixer drag, partial input and confirmation passed', flush=True)
        smoke.tap('Назад','content-desc')
        if rc35 and model == 'A8':
            smoke.tap('Компрессор',scroll=True)
            smoke.find('Кривая компрессии: вход и выход','content-desc')
            smoke.scroll_to('Порог, dBu')
            smoke.screenshot(directory, model+'-compressor')
            smoke.tap('Назад','content-desc')
        smoke.tap('Назад','content-desc')
        smoke.tap('Выйти из демо',scroll=True)
        if model in ('PA6', 'PA8'):
            smoke.find('Закрыть без сохранения изменений?')
            smoke.tap('Да')
        smoke.find('Попробовать демо · без процессора')
    if rc35 and landscape:
        calendar_screens(directory)
    print('Four offline demos: global Mute and master ±1 dB passed on Android '+smoke.adb('shell','getprop','ro.build.version.release').decode().strip())


if __name__=='__main__':
    out=Path(sys.argv[1])
    try:
        run(out,'--landscape' in sys.argv[2:])
    except Exception:
        smoke.screenshot(out,'failure')
        (out/'crash.txt').write_bytes(smoke.adb('logcat','-d','-b','crash',check=False))
        raise
