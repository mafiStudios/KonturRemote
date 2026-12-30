"""Exercise the APK on a fresh Android emulator in its offline demo mode."""

import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args, check=True):
    return subprocess.run(['adb', *args], check=check, capture_output=True, timeout=30).stdout


def hierarchy():
    adb('shell', 'rm', '-f', '/sdcard/kontur-ui.xml')
    adb('shell', 'uiautomator', 'dump', '/sdcard/kontur-ui.xml')
    return ET.fromstring(adb('exec-out', 'cat', '/sdcard/kontur-ui.xml'))


def find(value, prop='text', timeout=18):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            nodes = list(hierarchy().iter('node'))
            if any(n.get('text') in ("Pixel Launcher isn't responding", "Quickstep isn't responding") for n in nodes):
                wait = next((bounds(n) for n in nodes if n.get('text') == 'Wait'), None)
                if wait:
                    adb('shell', 'input', 'tap', *map(str, wait))
                    continue
            for node in nodes:
                if node.get(prop, '').casefold() == value.casefold() and bounds(node):
                    return node
        except (ET.ParseError, subprocess.CalledProcessError):
            pass
        time.sleep(0.35)
    try:
        visible = [n.get('text') or n.get('content-desc') for n in hierarchy().iter('node')]
    except (ET.ParseError, subprocess.CalledProcessError):
        visible = []
    raise AssertionError(f'Could not find {prop} {value!r}. Visible: {visible}')


def bounds(node):
    rect = rectangle(node)
    if not rect:
        return None
    x1, y1, x2, y2 = rect
    return ((x1 + x2) // 2, (y1 + y2) // 2)


def rectangle(node):
    match = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
    if not match:
        return None
    x1, y1, x2, y2 = map(int, match.groups())
    return (x1, y1, x2, y2) if x1 < x2 and y1 < y2 else None


def scroll_to(value, prop='text', down=True):
    for attempt in range(4):
        screen = hierarchy()
        scroll = next((node for node in screen.iter('node') if node.get('class') == 'android.widget.ScrollView'
                       and rectangle(node)), None)
        if scroll is None:
            return find(value, prop)
        x1, y1, x2, y2 = rectangle(scroll)
        for node in screen.iter('node'):
            rect = rectangle(node)
            if node.get(prop, '').casefold() == value.casefold() and rect and rect[3] - rect[1] >= 45:
                return node
        if attempt == 3:
            break
        x = x1 + (x2 - x1) // 10
        top, bottom = y1 + (y2 - y1) // 5, y2 - (y2 - y1) // 5
        start, end = (bottom, top) if down else (top, bottom)
        adb('shell', 'input', 'swipe', str(x), str(start), str(x), str(end), '400')
        time.sleep(0.35)
    return find(value, prop)


def tap(value, prop='text', scroll=None):
    node = find(value, prop) if scroll is None else scroll_to(value, prop, down=scroll)
    x, y = bounds(node)
    print(f'Tap {value!r} at ({x}, {y})', flush=True)
    adb('shell', 'input', 'tap', str(x), str(y))


def check_mixer_input():
    field = 'Вход 1 · уровень маршрута, дБ'
    toggle = 'Вход 1 · включение маршрута'
    original = find(field, 'content-desc').get('text')
    enabled = find(toggle, 'content-desc').get('text')
    slider = find('Вход 1 · регулятор уровня маршрута', 'content-desc')
    left, top, right, bottom = rectangle(slider)
    y = str((top + bottom) // 2)
    adb('shell', 'input', 'tap', str(left+(right-left)//3), y)
    assert find(field,'content-desc').get('text') == original, 'Track tap changed the mixer level'
    assert find(toggle,'content-desc').get('text') == enabled, 'Track tap changed route state'
    # A relative drag must move away from the nearer endpoint. The full
    # smoke reaches this step at -39 dB and a fresh demo can start at 0.
    before = -40.0 if enabled == 'Выкл' else float(original.replace(',', '.'))
    direction = 1 if before <= -20 else -1
    x = left+(right-left)//5 if direction > 0 else right-(right-left)//5
    adb('shell', 'input', 'swipe', str(x), y,
        str(x+direction*(right-left)*2//5), y, '650')
    find('Изменения применены')
    value = find(field, 'content-desc').get('text')
    after = float(value.replace(',', '.'))
    assert -40 < after < 0 and 10 < (after-before)*direction < 30, (before,after)
    tap(field, 'content-desc')
    adb('shell', 'input', 'keyevent', 'KEYCODE_MOVE_END', *(['KEYCODE_DEL'] * 8))
    adb('shell', 'input', 'text', '-1')
    time.sleep(0.4)
    tree = hierarchy()
    assert any(n.get('content-desc') == field and n.get('text') == '-1' for n in tree.iter('node'))
    assert not any(n.get('text') == 'Изменения применены' for n in tree.iter('node'))
    adb('shell', 'input', 'text', '.37')
    adb('shell', 'input', 'keyevent', 'KEYCODE_ENTER')
    find('Изменения применены')
    tap('Назад', 'content-desc')
    tap('Микшер')
    assert find(field, 'content-desc').get('text') == '-1.37'


def check_mixer_endpoint():
    field='Вход 1 · уровень маршрута, дБ'
    toggle='Вход 1 · включение маршрута'
    if find(toggle,'content-desc').get('text')=='Выкл':
        tap(toggle,'content-desc')
        find('Изменения применены')
    tap(field,'content-desc')
    adb('shell','input','keyevent','KEYCODE_MOVE_END',*(['KEYCODE_DEL']*8))
    adb('shell','input','text','-40')
    adb('shell','input','keyevent','KEYCODE_ENTER')
    find('Изменения применены')
    assert find(toggle,'content-desc').get('text')=='Выкл'
    assert find(field,'content-desc').get('text')=='—'
    tap('Вход 1 · увеличить уровень маршрута','content-desc')
    find('Изменения применены')
    assert find(field,'content-desc').get('text')=='-39.00'


def screenshot(directory, name):
    directory.mkdir(parents=True, exist_ok=True)
    (directory / (name + '.png')).write_bytes(adb('exec-out', 'screencap', '-p'))


def assert_primary(node):
    x1, y1, x2, y2 = rectangle(node)
    x, y = x1 + (x2 - x1) // 6, (y1 + y2) // 2
    raw = adb('exec-out', 'screencap')
    width, height, pixel_format, _ = struct.unpack_from('<4I', raw)
    assert pixel_format in (1, 2) and len(raw) == 16 + width * height * 4
    assert 0 <= x < width and 0 <= y < height
    offset = 16 + (y * width + x) * 4
    red, green, blue = raw[offset:offset+3]
    # Includes the seasonal green and ochre palettes as well as light/dark blue.
    palette = [(0,85,196),(8,117,216),(49,93,120),(40,101,94),(45,97,163),(118,88,57),(40,102,79)]
    assert any(max(abs(red-r),abs(green-g),abs(blue-b))<=18 for r,g,b in palette), (node.attrib,red,green,blue)


def tools_menu():
    for attempt in range(3):
        tap('Ещё')
        try:
            find('Оформление', timeout=4)
            break
        except AssertionError:
            if attempt == 2:
                raise


def appearance(mode):
    tools_menu()
    tap('Оформление')
    tap(mode)


def check_interrupted_write():
    package = 'local.kontur.remote'
    activity = package + '/.MainActivity'
    warning = 'Запись заблокирована · проверь настройки в KADSP'
    adb('shell', 'am', 'force-stop', package)
    # Reproduce a process death between sending the write and saving its result
    # without trying to change any real processor settings.
    preferences = (
        '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>'
        '<map><string name="pendingDeviceWrite">Прерванная запись C8</string></map>'
    ).encode()
    subprocess.run(
        ['adb', 'shell', '-T', f'run-as {package} sh -c "cat > shared_prefs/MainActivity.xml"'],
        input=preferences, check=True, timeout=30,
    )
    adb('shell', 'am', 'start', '-W', '-n', activity)
    find('Операция остановлена')
    tap('Понятно')
    find('Запись в этом сеансе остановлена. Подключись снова, чтобы считать текущее состояние процессора.')
    adb('shell', 'am', 'force-stop', package)
    adb('shell', 'am', 'start', '-W', '-n', activity)
    find(warning)
    tools_menu()
    tap('Журнал диагностики')
    report = find('Записи диагностики', 'content-desc').get('text', '')
    assert 'Прерванная запись C8' in report, report


def check_wide_channel_layout():
    graph=find('Амплитудно-частотная характеристика','content-desc')
    initial=rectangle(graph)
    gain=find('Усиление, дБ')
    assert initial[2] <= rectangle(gain)[0], (initial,rectangle(gain))
    find('Уровень сигнала')
    scroll_to('Задержка, мс')
    scroll_to('Добротность Q')
    assert rectangle(find('Амплитудно-частотная характеристика','content-desc'))==initial


def c8_wide_screens(directory):
    tap('Попробовать демо · без процессора')
    tap('C8')
    find('Демо C8 · целевая ПО 20020301_17 (имитация)')
    # Open a fully visible home control; the tablet nav bar remains outside the viewport.
    tap('Настроить каналы  ›',scroll=True)
    tap('Выходы')
    tap('Настройка · Выход 1','content-desc')
    check_wide_channel_layout()
    screenshot(directory,'C8-wide-settings')
    tap('Назад','content-desc')
    tap('Микшер')
    find('Вход 8 · регулятор уровня маршрута','content-desc')
    screenshot(directory,'C8-wide-mixer')
    tap('Назад','content-desc')
    tap('Компрессор')
    find('Кривая компрессии: вход и выход','content-desc')
    for label in ('Порог, dBu','Степень сжатия','Плавно / резко','Время атаки, мс','Время удержания, мс','Время отпускания, мс'):
        find(label,'content-desc')
    screenshot(directory,'C8-wide-compressor')
    tap('Назад','content-desc')
    tap('Назад','content-desc')
    tap('Выйти из демо',scroll=True)
    find('Попробовать демо · без процессора')


def pa_screens(directory, size):
    for model in ('PA6', 'PA8'):
        tap('Попробовать демо · без процессора')
        tap(model)
        find('Демо-режим')
        if size=='wide':
            # Move the home row away from the tablet taskbar before tapping.
            screenshot(directory, f'{model}-{size}-home')
            home_scroll=next(n for n in hierarchy().iter('node') if n.get('class')=='android.widget.ScrollView' and rectangle(n))
            x1,y1,x2,y2=rectangle(home_scroll)
            x=x1+(x2-x1)//3
            adb('shell','input','swipe',str(x),str(y1+(y2-y1)*2//3),str(x),str(y1+(y2-y1)//3),'400')
            tap('Пульт',scroll=True)
        else:
            tap('Пульт')
        find('Общая громкость', 'content-desc')
        find('Выходы сабвуфера', 'content-desc')
        find('Глобальный Mute', 'content-desc')
        screenshot(directory, f'{model}-{size}-remote')
        tap('Назад', 'content-desc')
        tap('Настроить каналы  ›')
        tap('Выходы')
        find('Выход 1')
        screenshot(directory, f'{model}-{size}-outputs')
        if size=='phone':
            tap('Микшер')
            check_mixer_endpoint()
            tap('Назад','content-desc')
        tap('Настройка')
        find('Амплитудно-частотная характеристика', 'content-desc')
        if size=='wide':
            check_wide_channel_layout()
        screenshot(directory, f'{model}-{size}-settings')
        tap('Назад', 'content-desc')
        tap('Назад', 'content-desc')
        tap('Выйти из демо')
        if size=='phone':
            find('Закрыть без сохранения изменений?')
            tap('ДА')
        find('Попробовать демо · без процессора')


def run(directory):
    adb('shell', 'wm', 'size', '864x1728')
    adb('shell', 'wm', 'density', '384')
    adb('shell', 'wm', 'dismiss-keyguard', check=False)
    print(adb('shell', 'am', 'start', '-W', '-n', 'local.kontur.remote/.MainActivity').decode(), flush=True)
    find('Подключи Контур')
    find('Подключиться')
    find('Kontur Remote')
    time.sleep(2)

    appearance('Светлое')
    find('Подключи Контур')
    screenshot(directory, '01-home-light')
    # The widget only opens the pult in this first iteration; no background writes.
    adb('shell','am','start','-W','-n','local.kontur.remote/.MainActivity','-a','local.kontur.remote.OPEN_REMOTE','-f','0x24000000')
    find('Включить управление музыкой')
    tap('Вернуться на главный экран', 'content-desc')
    tap('Пульт')
    find('Включить управление музыкой')
    find('Подключиться')
    tap('Вернуться на главный экран', 'content-desc')
    tools_menu()
    tap('Запускать с плеера')
    # Wait for the menu action to finish, then verify persistence by cold start.
    find('Подключи Контур')
    tools_menu()
    find('Запускать с плеера')
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    find('Подключи Контур')
    adb('shell', 'am', 'force-stop', 'local.kontur.remote')
    adb('shell', 'am', 'start', '-W', '-n', 'local.kontur.remote/.MainActivity')
    find('Включить управление музыкой')
    tap('Вернуться на главный экран', 'content-desc')
    tools_menu()
    tap('Запускать с плеера')
    pa_screens(directory, 'phone')
    tap('Попробовать демо · без процессора')
    tap('C8')
    find('Демо C8 · целевая ПО 20020301_17 (имитация)')
    tap('Пульт')
    find('Общая громкость', 'content-desc')
    find('Выходы сабвуфера', 'content-desc')
    screenshot(directory, 'C8-phone-remote')
    tap('Назад', 'content-desc')
    tap('Настроить каналы  ›')
    tap('Выходы')
    tap('Микшер')
    check_mixer_endpoint()
    tap('Назад','content-desc')
    tap('Назад','content-desc')
    tap('Выйти из демо')
    tap('Попробовать демо · без процессора')
    tap('A8')
    find('Демо A8 · версия ПО профиля не задана')
    tap('Пульт')
    find('Общая громкость', 'content-desc')
    find('Выходы сабвуфера', 'content-desc')
    find('Night Drive')
    tap('Быстрые пресеты', 'content-desc')
    tap('Настроить избранное…')
    titles=[n.get('text','') for n in hierarchy().iter('node') if n.get('text','').startswith(('1 · ','2 · '))]
    assert len(titles)==2, titles
    for title in titles: tap(title)
    tap('Сохранить')
    find('Избранные пресеты')
    second=next(n.get('text') for n in hierarchy().iter('node') if n.get('text','').startswith('2 · '))
    tap(second)
    tap('Активировать')
    find('Быстрые пресеты', 'content-desc')
    tap('Быстрые пресеты', 'content-desc')
    find(second+' ✓')
    first=next(n.get('text') for n in hierarchy().iter('node') if n.get('text','').startswith('1 · '))
    tap(first)
    tap('Активировать')
    find('Быстрые пресеты', 'content-desc')
    find('Night Drive')
    tap('Следующий трек', 'content-desc')
    find('Blue Hour')
    tap('Пауза', 'content-desc')
    find('Играть', 'content-desc')
    tap('Играть', 'content-desc')
    find('Пауза', 'content-desc')
    find('Выходы сабвуфера', 'content-desc')
    # Volume must survive closing/reopening the panel; both controls stay in place.
    tap('Убавить · Общая громкость', 'content-desc')
    def assert_volume(expected='-1.00 дБ'):
        end=time.monotonic()+15
        while time.monotonic()<end:
            if any(n.get('text','').replace(',', '.')==expected for n in hierarchy().iter('node')):
                return
            time.sleep(0.3)
        raise AssertionError('Master volume reading was not retained')
    assert_volume()
    time.sleep(1)
    tap('Назад', 'content-desc')
    tap('Пульт')
    assert_volume()
    tap('Прибавить · Общая громкость', 'content-desc')
    time.sleep(1)
    tap('Выходы сабвуфера', 'content-desc')
    names=[n.get('text','') for n in hierarchy().iter('node') if n.get('text','').startswith('Выход 1 · ')]
    assert names, 'No subwoofer selection'
    tap(names[0])
    tap('Сохранить')
    find('Сабвуфер', 'content-desc')
    tap('Убавить · Сабвуфер', 'content-desc')
    assert_volume()
    time.sleep(1)
    assert any(n.get('text','').replace(',', '.')=='+0.00 дБ' for n in hierarchy().iter('node')), 'Master value changed with subwoofer'
    # The first and last positions must coincide with the actual allowed range.
    for number, label, disabled in [('-40','-40.00 дБ','Убавить · Сабвуфер'),('15','+15.00 дБ','Прибавить · Сабвуфер'),('0','+0.00 дБ',None)]:
        tap('Ввести · Сабвуфер', 'content-desc')
        field=find('Сабвуфер', 'content-desc')
        assert field.get('class')=='android.widget.EditText', field.attrib
        tap('Сабвуфер','content-desc')
        adb('shell','input','keyevent','KEYCODE_MOVE_END',*(['KEYCODE_DEL']*12))
        adb('shell','input','text',number)
        tap('Готово')
        assert_volume(label)
        time.sleep(1)
        if disabled: assert find(disabled,'content-desc').get('enabled')=='false', disabled
        if number=='-40':
            mode='Режим общей громкости'
            master='Убавить · Общая громкость'
            assert find(mode,'content-desc').get('text')=='Общая + саб'
            assert find(master,'content-desc').get('enabled')=='false'
            tap(mode,'content-desc')
            assert find(mode,'content-desc').get('text')=='Общая без саба'
            assert find(master,'content-desc').get('enabled')=='true'
            tap(master,'content-desc')
            assert_volume('-1.00 дБ')
            time.sleep(1)
            assert find('Ввести · Сабвуфер','content-desc').get('text','').replace(',','.')=='-40.00 дБ'
            tap('Назад','content-desc')
            tap('Пульт')
            assert find(mode,'content-desc').get('text')=='Общая без саба'
            tap('Прибавить · Общая громкость','content-desc')
            time.sleep(1)
            tap(mode,'content-desc')
            assert find(mode,'content-desc').get('text')=='Общая + саб'
            assert find(master,'content-desc').get('enabled')=='false'
    tap('Выходы сабвуфера', 'content-desc')
    tap('Нет')
    find('Выходы сабвуфера', 'content-desc')
    assert not any(n.get('content-desc')=='Сабвуфер' and rectangle(n) for n in hierarchy().iter('node')), 'Subwoofer slider should be hidden'
    find('Глобальный Mute', 'content-desc')
    tap('Глобальный Mute', 'content-desc')
    find('Снять глобальный Mute', 'content-desc')
    tap('Снять глобальный Mute', 'content-desc')
    find('Глобальный Mute', 'content-desc')
    tap('Назад', 'content-desc')
    tap('Настроить каналы  ›')

    audible = 'Вход 1. Звук включён. Отключить звук'
    muted = 'Вход 1. Звук выключен. Включить звук'
    x1, _, x2, y2 = rectangle(find(audible, 'content-desc'))
    quick_tap = f'input tap {(x1 + x2) // 2} {y2 - 5}'
    adb('shell', ' && '.join([quick_tap] * 4))
    screen = hierarchy()
    states = {node.get('content-desc') for node in screen.iter('node') if bounds(node)}
    assert audible in states or muted in states, states
    assert not any(node.get('text') == 'Отправляется…' for node in screen.iter('node'))
    if muted in states:
        tap(muted, 'content-desc')
        find(audible, 'content-desc')
    for _ in range(2):
        tap(audible, 'content-desc')
        find(muted, 'content-desc')
        tab = find('Входы')
        assert tab.get('selected') == 'true' and tab.get('enabled') == 'true'
        assert_primary(tab)
        tap(muted, 'content-desc')
        find(audible, 'content-desc')

    tap('Синхронизация')
    tap('Добавить связь')
    for channel in (1, 2):
        choice = next(n.get('text') for n in hierarchy().iter('node')
                      if n.get('text', '').startswith(f'Вход {channel} · '))
        tap(choice)
    tap('Mute', scroll=True)
    tap('Сохранить')
    tap(audible, 'content-desc')
    find(muted, 'content-desc')
    find('Вход 2. Звук выключен. Включить звук', 'content-desc')
    tap(muted, 'content-desc')
    find('Вход 2. Звук включён. Отключить звук', 'content-desc')

    tap('Настроить')
    assert_primary(find('Полярность +'))
    tap('Тип: PEQ ▾', scroll=True)
    tap('Low-shelf')
    find('Тип: Low-shelf ▾')
    tap('Полоса включена', 'content-desc', scroll=True)
    find('Полоса выключена', 'content-desc')
    find('Изменения применены')
    assert not any(n.get('text') == 'Применить' for n in hierarchy().iter('node'))
    scroll_to('Тип: Low-shelf ▾')
    scroll_to('Полоса выключена', 'content-desc')
    tap('Сбросить EQ', scroll=True)
    find('Сбросить эквалайзер?')
    tap('Отмена')
    scroll_to('Полоса выключена', 'content-desc', down=False)
    tap('Сбросить EQ', scroll=True)
    tap('Сбросить')
    scroll_to('Тип: PEQ ▾', down=False)
    scroll_to('Полоса включена', 'content-desc', down=False)
    find('Изменения применены')
    assert_primary(scroll_to('Полоса включена', 'content-desc'))
    first_band = scroll_to('Полоса 1 из 10', 'content-desc', down=False)
    assert first_band.get('selected') == 'true'
    assert_primary(first_band)
    screenshot(directory, '02-equalizer-light')
    tap('Выключить все полосы EQ', scroll=False)
    scroll_to('Полоса выключена', 'content-desc')
    find('Изменения применены')
    tap('Включить все полосы EQ', scroll=False)
    scroll_to('Полоса включена', 'content-desc')
    find('Изменения применены')

    tap('Назад', 'content-desc')
    tap('Выходы')
    tap('Микшер')
    level = find('Вход 1 · уровень маршрута, дБ', 'content-desc')
    unit = find('дБ')
    increase = find('Вход 1 · увеличить уровень маршрута', 'content-desc')
    on = find('Вкл')
    assert bounds(level)[0] < bounds(unit)[0] < bounds(increase)[0] < bounds(on)[0]
    find('Выкл')
    tap('Вход 1 · уменьшить уровень маршрута', 'content-desc')
    find('Изменения применены')
    assert find('Вход 1 · уровень маршрута, дБ', 'content-desc').get('text') == '-1.00'
    tap('Вход 1 · включение маршрута', 'content-desc')
    find('Изменения применены')
    tap('Вход 1 · включение маршрута', 'content-desc')
    assert find('Вход 1 · уровень маршрута, дБ', 'content-desc').get('text') == '-1.00'
    find('Изменения применены')
    screenshot(directory, '03-mixer-light')
    check_mixer_endpoint()
    check_mixer_input()

    tap('Назад', 'content-desc')
    tap('Настройка')
    try:
        find('ФВЧ · Срез включён', 'content-desc', timeout=3)
    except AssertionError:
        tap('ФВЧ · Срез выключен', 'content-desc')
        find('Изменения применены')
    tap('Сбросить EQ', scroll=True)
    tap('Сбросить')
    find('Изменения применены')
    scroll_to('ФВЧ · Срез включён', 'content-desc', down=False)
    tap('Назад', 'content-desc')
    tap('Компрессор')
    scroll_to('Время атаки, мс')
    tap('Назад', 'content-desc')
    tap('Назад', 'content-desc')
    tools_menu()
    tap('Журнал диагностики')
    log = find('Записи диагностики', 'content-desc').get('text', '')
    # Four expected demo sessions: connect, two explicit preset changes,
    # then one shared session for all subsequent controls. No extra sessions
    # should be started by opening panels or changing individual sliders.
    assert log.count('Подготовка сеанса записи: идентификация 0x30') == 4, log
    assert log.count('Процессор подтвердил приём команды (ACK)') >= 4, log
    assert 'Запись подтверждена обратным чтением' not in log, log
    assert 'Защита записи:' not in log, log
    find('Сохранить TXT')
    find('Копировать')
    screenshot(directory, '07-diagnostics-light')
    tap('Вернуться на главный экран', 'content-desc')
    appearance('Тёмное')
    find('Демо-режим')
    screenshot(directory, '04-home-dark')
    tap('Настроить каналы  ›')
    find('Входы')
    screenshot(directory, '05-inputs-dark')
    tap('Назад', 'content-desc')
    adb('shell', 'wm', 'size', '768x1728')
    adb('shell', 'settings', 'put', 'system', 'font_scale', '1.3')
    time.sleep(2)
    tap('Настроить каналы  ›')
    tap('Выходы')
    mixer = find('Микшер')
    compressor = find('Компрессор')
    assert rectangle(compressor)[1] > rectangle(mixer)[3]
    tap('Микшер')
    plus = find('Вход 1 · увеличить уровень маршрута', 'content-desc')
    x1, y1, x2, y2 = rectangle(plus)
    assert x2-x1 >= 115 and y2-y1 >= 115
    assert rectangle(find('Вкл'))[1] > y2
    screenshot(directory, '06-mixer-large-text')
    tap('Назад', 'content-desc')
    tap('Назад', 'content-desc')
    # Use a realistic tablet viewport, then check all ten output cards.
    adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
    adb('shell', 'wm', 'size', '1200x1920')
    adb('shell', 'wm', 'density', '320')
    try:
        # Density changes can overlap Android's rotation request. Wait for a
        # landscape framebuffer before interacting with the tablet window.
        for _ in range(6):
            adb('shell', 'wm', 'user-rotation', 'lock', '1')
            time.sleep(1)
            width, height = struct.unpack_from('>2I', adb('exec-out', 'screencap', '-p'), 16)
            if width > height:
                break
        assert width > height, (width, height)
        tap('Настроить каналы  ›')
        tap('Выходы')
        first, sixth = find('Выход 1'), find('Выход 6')
        assert abs(bounds(first)[1] - bounds(sixth)[1]) < 12
        assert bounds(first)[0] < bounds(sixth)[0]
        visible = {node.get('text') for node in hierarchy().iter('node') if rectangle(node)}
        assert all(f'Выход {number}' in visible for number in range(1, 11)), visible
        screenshot(directory, '08-tablet-outputs')
        tap('Микшер')
        find('Вход 8 · регулятор уровня маршрута', 'content-desc')
        screenshot(directory, '09-tablet-mixer')
        check_mixer_input()
        tap('Назад', 'content-desc')
        tap('Настройка')
        graph = find('Амплитудно-частотная характеристика', 'content-desc')
        initial_graph=rectangle(graph)
        gain=find('Усиление, дБ')
        assert initial_graph[2] <= rectangle(gain)[0], (initial_graph,rectangle(gain))
        find('Уровень сигнала')
        for label in ('Задержка, мс', 'Полярность +', 'Кроссовер', 'Добротность Q', 'Сбросить EQ'):
            scroll_to(label)
        assert rectangle(find('Амплитудно-частотная характеристика','content-desc'))==initial_graph
        scroll_to('Полоса 15 из 15', 'content-desc', down=False)
        filter_switch = scroll_to('ФВЧ · Срез включён', 'content-desc', down=False)
        assert filter_switch.get('selected') == 'true'
        screenshot(directory, '10-tablet-settings')
        tap('Назад', 'content-desc')
        tap('Компрессор')
        find('Кривая компрессии: вход и выход', 'content-desc')
        find('Уровень сигнала')
        for label in ('Порог, dBu', 'Степень сжатия', 'Плавно / резко',
                      'Время атаки, мс', 'Время удержания, мс', 'Время отпускания, мс'):
            find(label, 'content-desc')
        screenshot(directory, '11-tablet-compressor')
        tap('Назад', 'content-desc')
        tap('Назад', 'content-desc')
        tap('Выйти из демо')
        pa_screens(directory, 'wide')
        c8_wide_screens(directory)
        tap('Попробовать демо · без процессора')
        tap('A8')
        find('Можно пробовать настройки и следить за уровнем тестового сигнала.')
        tap('Настроить каналы  ›')
        find('Вход 1. Звук включён. Отключить звук', 'content-desc')
        tap('Выходы')
        # TOSLINK has no crossover or PEQ on A8. Select its exact card,
        # rather than relying on an off-screen row in the channel picker.
        tap('Настройка · Выход 10','content-desc',scroll=True)
        graph=find('Амплитудно-частотная характеристика','content-desc')
        gain=find('Усиление, дБ')
        assert rectangle(graph)[2]<=rectangle(gain)[0]
        assert not any(n.get('text')=='Кроссовер' for n in hierarchy().iter('node'))
        screenshot(directory,'12-tablet-toslink')
        # Changing smallest width must not close the active settings dialog.
        title=next(n.get('text') for n in hierarchy().iter('node') if n.get('text','').startswith('Выход 10 ·'))
        adb('shell','wm','size','720x1600')
        time.sleep(2)
        find(title)
        graph=find('Амплитудно-частотная характеристика','content-desc')
        gain=find('Усиление, дБ')
        assert rectangle(graph)[2]<=rectangle(gain)[0], (rectangle(graph),rectangle(gain))
        assert rectangle(find('Усиление, дБ','content-desc'))[3]-rectangle(find('Усиление, дБ','content-desc'))[1]>=70
        screenshot(directory,'13-short-wide-toslink')
    except Exception:
        screenshot(directory, 'landscape-failure')
        (directory / 'landscape-failure.xml').write_bytes(ET.tostring(hierarchy(), encoding='utf-8'))
        (directory / 'landscape-crash.txt').write_bytes(adb('logcat','-d','-b','crash',check=False))
        raise
    finally:
        adb('shell', 'wm', 'user-rotation', 'free')


if __name__ == '__main__':
    output = Path(sys.argv[1])
    try:
        run(output)
        check_interrupted_write()
        print('Android demo and write recovery smoke passed')
    except Exception:
        screenshot(output, 'failure')
        (output / 'failure.xml').write_bytes(ET.tostring(hierarchy(), encoding='utf-8'))
        raise
