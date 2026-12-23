"""Disposable emulator only; caller verifies matching signer before invoking."""
import importlib.util
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

spec=importlib.util.spec_from_file_location('kontur_smoke',Path(__file__).with_name('android-smoke.py'))
smoke=importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
pkg='local.kontur.remote'


def theme():
    xml=smoke.adb('shell','run-as',pkg,'cat','shared_prefs/appearance.xml')
    node=ET.fromstring(xml).find("int[@name='themeMode']")
    return None if node is None else node.get('value')


def run(old,new):
    smoke.adb('install',str(old))
    smoke.adb('shell','am','start','-W','-n',pkg+'/.MainActivity')
    smoke.find('Подключи Контур')
    smoke.appearance('Тёмное')
    smoke.find('Подключи Контур')
    for _ in range(10):
        if theme()=='2':break
        time.sleep(.25)
    assert theme()=='2', 'Disposable preference was not saved before upgrade'
    smoke.adb('shell','am','force-stop',pkg)
    # Normal Android update; fail if the installation is incompatible.
    smoke.adb('install','-r',str(new))
    smoke.adb('shell','am','start','-W','-n',pkg+'/.MainActivity')
    smoke.find('Подключи Контур')
    assert theme()=='2', 'Appearance preference was lost during update'
    print('Ordinary upgrade preserved the disposable appearance setting')


if __name__=='__main__':
    run(Path(sys.argv[1]),Path(sys.argv[2]))
