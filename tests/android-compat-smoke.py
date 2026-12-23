"""Offline app launch and core UI navigation on older Android versions."""
import importlib.util
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location('kontur_smoke', Path(__file__).with_name('android-smoke.py'))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def run(directory):
    smoke.adb('shell','wm','size','864x1728')
    smoke.adb('shell','wm','density','384')
    smoke.adb('shell','wm','dismiss-keyguard',check=False)
    smoke.adb('shell','am','start','-W','-n','local.kontur.remote/.MainActivity')
    smoke.find('Подключи Контур')
    smoke.find('Попробовать демо · без процессора')
    for model in ('A8','C8','PA6','PA8'):
        smoke.tap('Попробовать демо · без процессора')
        smoke.tap(model)
        smoke.find('Демо-режим')
        smoke.tap('Пульт',scroll=True)
        smoke.find('Общая громкость','content-desc')
        smoke.find('Выходы сабвуфера','content-desc')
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
        smoke.tap('Назад','content-desc')
        smoke.tap('Назад','content-desc')
        smoke.tap('Выйти из демо',scroll=True)
        smoke.find('Попробовать демо · без процессора')
    print('Four offline demo models opened on Android '+smoke.adb('shell','getprop','ro.build.version.release').decode().strip())


if __name__=='__main__':
    out=Path(sys.argv[1])
    try:
        run(out)
    except Exception:
        smoke.screenshot(out,'failure')
        (out/'crash.txt').write_bytes(smoke.adb('logcat','-d','-b','crash',check=False))
        raise
