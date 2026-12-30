"""Сравнивает скорость двух сборок на одном эмуляторе, по очереди: python3 tools/speed-android.py было.apk стало.apk"""
import re, statistics as st, subprocess, sys, time
PKG = 'com.teamcargo.pomogayka'; SEC = 40
def sh(c, t=90): return subprocess.run(['adb', 'shell', c], capture_output=True, text=True, timeout=t).stdout.strip()
def ticks(p):      # процессорное время: всё приложение и отдельно главный поток, сотые доли секунды
    f = lambda path: sum(map(int, sh(f'cat {path}').rsplit(')', 1)[1].split()[11:13]))
    return f(f'/proc/{p}/stat'), f(f'/proc/{p}/task/{p}/stat')
def frames():      # сколько главный поток занят одним кадром: мозг + рисование, мс
    out = []; head = None
    for l in sh(f'dumpsys gfxinfo {PKG} framestats').splitlines():
        c = l.strip().rstrip(',').split(',')
        if 'HandleInputStart' in c: head = c; continue
        if head and len(c) >= len(head) - 1 and c[0].isdigit():
            d = dict(zip(head, map(int, c)))
            if d['SyncQueued'] > d['HandleInputStart'] > 0: out.append(((d['SyncQueued'] - d['HandleInputStart']) / 1e6, (d['SyncQueued'] - d['DrawStart']) / 1e6))
        elif head and not (c[0].isdigit()): head = None
    return out
def run(apk):
    sh(f'pm uninstall {PKG}'); subprocess.run(['adb', 'install', '-g', apk], check=True, capture_output=True)
    sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow; logcat -c; input keyevent KEYCODE_HOME; am start-foreground-service -n {PKG}/.FloatingAssistantService'); time.sleep(20)
    p = sh(f'pidof {PKG}'); sh(f'dumpsys gfxinfo {PKG} reset'); a = ticks(p); t = time.time(); all_ = []
    while time.time() - t < SEC: time.sleep(4); all_ += frames()
    b = ticks(p); sec = time.time() - t; n = int(re.search(r'Total frames rendered: (\d+)', sh(f'dumpsys gfxinfo {PKG}')).group(1))
    q = lambda k, f: f([x[k] for x in all_]) if all_ else 0; p95 = lambda v: sorted(v)[int(len(v) * .95)]
    gc = sh(f'logcat -d | grep -c "{p}.*GC freed"')
    print(f'{apk:14} кадров {n / sec:5.1f}/с | процессор {(b[0]-a[0]) / sec:4.0f}%, главный поток {(b[1]-a[1]) / sec:4.0f}% | на кадр {(b[0]-a[0]) * 10 / max(n, 1):5.1f} мс, главный {(b[1]-a[1]) * 10 / max(n, 1):5.1f} мс'
          f' | кадр в главном потоке: обычно {q(0, st.median):5.2f}, 95% {q(0, p95):6.2f} мс; рисование {q(1, st.median):5.2f}, 95% {q(1, p95):6.2f} мс (по {len(all_)}) | уборок памяти {gc} | заминок', sh('logcat -d -s Pomogayka:I | grep -c заминка'), flush=True)
subprocess.run(['adb', 'root'], capture_output=True); time.sleep(4); subprocess.run(['adb', 'wait-for-device'])
for _ in range(3):
    for a in sys.argv[1:]: run(a)
