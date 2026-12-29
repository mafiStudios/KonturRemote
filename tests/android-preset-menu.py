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


def export_kapa(model, replacements=None):
    import zlib
    smoke.tap('Пресеты: сохранённые настройки звука', 'content-desc', scroll=True)
    if model in ('A8', 'C8'):
        smoke.tap('Экспорт')
    smoke.tap('Один файл KAPA')
    smoke.tap('Save', scroll=None)
    smoke.find('Демо-режим')
    filename = 'Kontur_Demo.kapa' if model == 'A8' else model+'-presets.kapa'
    body = bytearray(5) + bytes([10])
    for slot in range(1,11):
        record = (Path(os.environ['ASW_REFERENCE']) / f'{model}-slot-{slot}.asw').read_bytes()
        record = (replacements or {}).get(slot, record)
        body.extend(bytes([0,slot])+(len(record)+4).to_bytes(4,'little')+record)
    expected = zlib.crc32(body).to_bytes(4,'big') + body
    for _ in range(20):
        paths = smoke.adb('shell','find','/sdcard/','-name',filename,check=False).decode().splitlines()
        if any(p.endswith('/'+filename) and smoke.adb('exec-out','cat',p,check=False)==expected for p in paths):
            print(model, 'KAPA exact match',len(expected),flush=True)
            return
        time.sleep(.5)
    raise AssertionError((model, filename, paths))


def export_folder(model):
    smoke.tap('Пресеты: сохранённые настройки звука', 'content-desc', scroll=True)
    if model in ('A8','C8'):
        smoke.tap('Экспорт')
        smoke.tap('Отдельные ASW в папку')
    else:
        smoke.tap('Все ячейки в папку ASW')
    smoke.find('Use this folder')
    folder = 'KonturTest' + model
    create = next(n for n in smoke.hierarchy().iter('node')
                  if 'documentsui' in n.get('package', '') and
                  ('create_dir' in n.get('resource-id', '') or 'new folder' in n.get('content-desc', '').lower()))
    smoke.adb('shell', 'input', 'tap', *map(str, smoke.bounds(create)))
    smoke.find('android.widget.EditText', 'class')
    smoke.adb('shell', 'input', 'text', folder)
    smoke.tap('OK')
    smoke.find(folder)
    smoke.tap('Use this folder')
    smoke.tap('Allow')
    smoke.find('Демо-режим')
    for _ in range(30):
        paths = smoke.adb('shell','find','/sdcard/', '-name', model+'-*-??.asw',check=False).decode().splitlines()
        files = [name for name in paths if '/'+folder+'/' in name]
        if len(files) == 10:
            break
        time.sleep(.5)
    if len(files) != 10:
        raise AssertionError((model, paths))
    for slot, path in enumerate(sorted(files),1):
        expected = (Path(os.environ['ASW_REFERENCE']) / f'{model}-slot-{slot}.asw').read_bytes()
        if not path.endswith(f'-{slot:02}.asw') or smoke.adb('exec-out','cat',path) != expected:
            raise AssertionError((model,slot,path))
    print(model, '10 ASW exact matches', flush=True)


def copy_channel(model):
    smoke.tap('Настроить каналы  ›', scroll=True)
    smoke.tap('Выходы')
    smoke.find('Выход 1')

    def prepare():
        smoke.tap('Выход 1')
        smoke.tap('Копировать настройки')
        smoke.tap('Выход 2')
        smoke.find('Копировать настройки')
        option = next(n.get('text') for n in smoke.hierarchy().iter('node')
                      if n.get('text','').startswith('Вставить из «Выход 1'))
        smoke.tap(option)
        smoke.find('Выход 1 → Выход 2')

    prepare()
    smoke.tap('Отмена')
    prepare()
    smoke.tap('Вставить')
    time.sleep(1)
    prepare()
    if not any('Нет изменений.' in n.get('text','') for n in smoke.hierarchy().iter('node')):
        raise AssertionError('Channel still differs after paste')
    smoke.tap('Закрыть')
    smoke.tap('Назад','content-desc')
    smoke.tap('Выйти из демо',scroll=True)
    if model.startswith('PA'):
        smoke.tap('Да')
    smoke.find('Попробовать демо · без процессора')
    print(model,'copy confirmed and no residual changes',flush=True)


def import_kapa(model):
    name = model+'.kapa'
    path = '/sdcard/Download/'+name
    smoke.adb('push', str(Path(os.environ['ASW_REFERENCE']) / name), path)
    smoke.adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+path)
    smoke.tap('Пресеты: сохранённые настройки звука','content-desc',scroll=True)
    smoke.tap('Загрузить несколько пресетов на устройство' if model.startswith('PA') else 'Импорт')
    time.sleep(1)
    if name not in [n.get('text') for n in smoke.hierarchy().iter('node')]:
        smoke.tap('Show roots','content-desc')
        smoke.tap('Downloads')
    smoke.tap(name)
    smoke.find('Загрузка пресетов · Демо')
    smoke.tap('Далее')
    smoke.find('Заменить в демо?')
    smoke.tap('Назад')
    smoke.tap('Далее')
    smoke.tap('Начать загрузку')
    for _ in range(10):
        rows=list(smoke.hierarchy().iter('node'))
        if any(n.get('content-desc')=='Пресеты: сохранённые настройки звука' and n.get('enabled')=='true' for n in rows):
            break
        time.sleep(.3)
    names=cells(model)
    if any(n.startswith('1 · Import') for n in names) or not all(f'{i} · Import{i}' in names for i in (2,3)):
        raise AssertionError((model,names))
    smoke.tap('Отмена' if model.startswith('PA') else 'Закрыть')
    smoke.tap('Выйти из демо',scroll=True)
    smoke.find('Попробовать демо · без процессора')
    print(model,'KAPA import confirmed, slot 1 preserved',flush=True)


def import_multiple(model):
    root = Path(os.environ['ASW_REFERENCE'])
    files = {}
    for slot in (2, 3):
        name = f'{model}-{slot}.asw'
        record = (root / f'{model}-slot-{slot}.asw').read_bytes()
        files[f'Batch{slot}'] = f'Batch{slot}'.encode().ljust(32, bytes(1)) + record[32:]
        (root / name).write_bytes(files[f'Batch{slot}'])
        path = '/sdcard/Download/' + name
        smoke.adb('push', str(root / name), path)
        smoke.adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+path)
    smoke.tap('Пресеты: сохранённые настройки звука','content-desc',scroll=True)
    smoke.tap('Загрузить несколько пресетов на устройство' if model.startswith('PA') else 'Импорт')
    time.sleep(1)
    first = model+'-2.asw'
    if first not in [n.get('text') for n in smoke.hierarchy().iter('node')]:
        smoke.tap('Show roots','content-desc')
        smoke.tap('Downloads')
    x,y = map(str,smoke.bounds(smoke.find(first)))
    smoke.adb('shell','input','swipe',x,y,x,y,'900')
    smoke.tap(model+'-3.asw')
    buttons = list(smoke.hierarchy().iter('node'))
    accept = next(n for n in buttons if n.get('text','').lower() in ('open','select')
                  or n.get('content-desc','').lower() in ('open','select'))
    smoke.adb('shell','input','tap',*map(str,smoke.bounds(accept)))
    smoke.find('Загрузка пресетов · Демо')
    expected = {}
    for index, slot in enumerate((4,5)):
        nodes = list(smoke.hierarchy().iter('node'))
        name = next(n.get('text').split(' · ')[1] for n in nodes
                    if n.get('text','').startswith(f'{index+1} · Batch'))
        expected[slot] = files[name]
        picker = [n for n in nodes if n.get('class')=='android.widget.Spinner'][index]
        smoke.adb('shell','input','tap',*map(str,smoke.bounds(picker)))
        choice = next(n for n in smoke.hierarchy().iter('node') if n.get('text','').startswith(f'[{slot}] '))
        smoke.adb('shell','input','tap',*map(str,smoke.bounds(choice)))
    smoke.tap('Далее')
    smoke.find('Заменить в демо?')
    smoke.tap('Начать загрузку')
    for _ in range(10):
        if any(n.get('content-desc')=='Пресеты: сохранённые настройки звука' and n.get('enabled')=='true'
               for n in smoke.hierarchy().iter('node')):
            break
        time.sleep(.3)
    export_kapa(model, expected)
    smoke.tap('Выйти из демо',scroll=True)
    smoke.find('Попробовать демо · без процессора')


def check(model):
    smoke.tap('Попробовать демо · без процессора')
    smoke.tap(model)
    smoke.find('Демо-режим')
    if {'A8','C8','PA6','PA8','Отмена'} <= {n.get('text') for n in smoke.hierarchy().iter('node')}:
        smoke.tap(model)
    if os.environ.get('MULTI_ONLY'):
        import_multiple(model)
        return
    if os.environ.get('IMPORT_ONLY'):
        import_kapa(model)
        return
    if os.environ.get('COPY_ONLY'):
        copy_channel(model)
        return
    if os.environ.get('ASW_BATCH'):
        export_kapa(model)
        export_folder(model)
        smoke.tap('Выйти из демо',scroll=True)
        smoke.find('Попробовать демо · без процессора')
        return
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
            print([(n.get('resource-id'),n.get('content-desc')) for n in smoke.hierarchy().iter('node') if n.get('clickable')=='true'])
            raise
