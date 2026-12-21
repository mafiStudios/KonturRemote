from pathlib import Path
import runpy,struct,sys,time
ui=runpy.run_path('tests/android-smoke.py')
adb,tap,find,shot=[ui[k] for k in ('adb','tap','find','screenshot')]
wide=sys.argv[1]=='wide'
out=Path('reports')
adb('shell','wm','size','1200x1920' if wide else '864x1728')
adb('shell','wm','density','320' if wide else '384')
adb('shell','wm','dismiss-keyguard')
for _ in range(8):
    adb('shell','wm','user-rotation','lock','1' if wide else '0')
    time.sleep(1)
    w,h=struct.unpack_from('>2I',adb('exec-out','screencap','-p'),16)
    if (w>h)==wide: break
assert (w>h)==wide
print(w,h)
adb('shell','am','start','-W','-n','local.kontur.remote/.MainActivity')
try:
    tap('Попробовать демо · без процессора')
    find('Можно пробовать настройки и следить за уровнем тестового сигнала.')
    shot(out,'demo')
    tap('Громкость')
    find('Общая громкость','content-desc')
    shot(out,'remote')
    adb('shell','input','keyevent','4')
    tap('Настроить каналы  ›')
    find('Входы')
    shot(out,'inputs')
    tap('Выходы')
    find('Выход 1')
    shot(out,'outputs')
    tap('Настройка')
    time.sleep(1)
    shot(out,'settings')
finally:
    adb('shell','am','force-stop','local.kontur.remote')
