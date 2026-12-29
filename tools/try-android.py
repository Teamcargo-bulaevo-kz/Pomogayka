"""Играет с питомцем на эмуляторе: кнопки, глажка, «отодвинули», клубок, лазанье, выживание. Итог — папка try/."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
PART = sys.argv[1]; PKG = 'com.teamcargo.pomogayka'; SVC = PKG + '/.FloatingAssistantService'
os.makedirs('try', exist_ok=True)
bad = []
log = open('try/report.txt', 'w')
def say(*a):
    s = ' '.join(str(x) for x in a); print(s, flush=True); log.write(s + '\n'); log.flush()
def sh(c, t=60):
    return subprocess.run(['adb', 'shell', c], capture_output=True, text=True, timeout=t).stdout.strip()
def shot(n): open(f'try/{n}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def check(name, ok, extra=''):
    say('OK ' if ok else 'ПЛОХО', name, extra)
    if not ok: bad.append(name)
def tap_text(t, scrolls=4):
    for _ in range(scrolls + 1):
        sh('uiautomator dump /sdcard/u.xml'); x = sh('cat /sdcard/u.xml')
        try:
            for n in ET.fromstring(x[x.index('<?xml'):] if '<?xml' in x else x).iter('node'):
                if t in n.get('text', '') and n.get('clickable') == 'true':
                    a = list(map(int, re.findall(r'\d+', n.get('bounds')))); sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); return True
        except Exception as e: say('dump:', e)
        sh('input swipe 900 1700 900 900 300'); time.sleep(1)
    return False
def frames():
    """Рамки окон-накладок приложения: питомец, клубок…"""
    out = []; d = sh('dumpsys window windows')
    for w in re.split(r'\n  Window #\d+ ', d):
        if PKG in w.split('\n')[0] and 'APPLICATION_OVERLAY' in w:
            m = re.search(r'\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', w)
            if m: out.append(tuple(map(int, m.groups())))
    return out
def pet(): f = frames(); return max(f, key=lambda r: (r[2]-r[0])*(r[3]-r[1])) if f else None
def cmd(a): sh(f'am start-foreground-service -n {SVC} -a {PKG}.{a}')
def pid(): return sh(f'pidof {PKG}')
def rec(n, sec): return subprocess.Popen(['adb', 'shell', f'screenrecord --time-limit {sec} --size 540x1140 --bit-rate 3000000 /sdcard/{n}.mp4'])
def pull(p, n): p.wait(); time.sleep(1); subprocess.run(['adb', 'pull', f'/sdcard/{n}.mp4', f'try/{n}.mp4'], capture_output=True)

subprocess.run(['adb', 'root'], capture_output=True); time.sleep(4); subprocess.run(['adb', 'wait-for-device'])
subprocess.run(['adb', 'install', '-r', '-g', 'app-debug.apk'], check=True)
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow'); sh('logcat -c')

def part_app():
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(5); shot('01_app')
    check('кнопка «Показать» нажимается', tap_text('Показать')); time.sleep(3); shot('02_shown')
    check('питомец на экране', pet() is not None, pet())
    for t, n in (('Котик', 'cat'), ('Собачка', 'dog'), ('Лисёнок', 'fox')):
        check(f'выбор «{t}»', tap_text(t, 0)); time.sleep(3); shot('03_' + n)
    for t in ('Погладить', 'Прикол', 'Полазить', 'Характер', 'Окрас', 'Каждые'):
        check(f'кнопка «{t}»', tap_text(t)); time.sleep(1)
    shot('04_app_down')

def show(where='am start -a android.intent.action.DIAL'):
    # не «Настройки»: там Android сам прячет накладки, и касания до питомца не доходят
    sh(f'am start-foreground-service -n {SVC}'); time.sleep(3); sh(where); time.sleep(5)

def journal(): return sh('logcat -d -s Pomogayka:I')

def part_climb():
    sh(f'settings put secure enabled_accessibility_services {PKG}/.ScreenLinesService; settings put secure accessibility_enabled 1')
    show(); check('служба полосок работает', 'ScreenLinesService' in sh('dumpsys accessibility | grep -A8 "Bound services"'))
    r = rec('climb', 60); time.sleep(1); cmd('CLIMB'); pos = set()
    for i in range(12): time.sleep(3.5); pos.add(pet()); shot(f'10_climb_{i:02d}')
    check('лазает: меняет место', len(pos) > 4, sorted(p for p in pos if p)); pull(r, 'climb')

def part_play():
    show('input keyevent KEYCODE_HOME'); r = rec('play', 60); time.sleep(1)
    cmd('PET'); time.sleep(2.5); shot('20_pet'); time.sleep(4)
    for _ in range(20):      # дождаться, пока сидит на месте
        p = pet(); time.sleep(.5)
        if p == pet(): break
    cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2
    away = lambda q: ((q[0]-p[0])**2 + (q[1]-p[1])**2) ** .5 / (p[2]-p[0])
    sh(f'input swipe {cx} {cy} {cx+(60 if cx < 540 else -60)} {cy} 120'); t0 = time.time(); way = []
    while time.time() - t0 < 5: way.append((round(time.time() - t0, 1), round(away(pet()), 1)))
    shot('21_shoved'); say('  как понял:', sh('logcat -d -s Pomogayka:I | tail -3'))
    check('понял, что отодвинули', 'жест: отодвинули' in journal())
    check('отодвинули — ушёл', max(w for _, w in way) > 0.8, f'(секунда, ширин от места): {way}')
    late = [w for s, w in way if s > 2.8]
    check('5 секунд не возвращается', bool(late) and min(late) > 0.8, f'ближе всего {min(late, default=0)}')
    # погладить пальцем: туда-сюда, не сдвигается
    p = pet(); cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2; ev = f'input motionevent DOWN {cx} {cy}; ' + ''.join(f'input motionevent MOVE {cx + d} {cy}; ' for d in (40, -40) * 4)
    sh(f'input motionevent DOWN {cx} {cy}'); p = pet(); sh(ev.split('; ', 1)[1]); time.sleep(.7); g = pet(); shot('21_stroke'); sh(f'input motionevent UP {cx} {cy}')
    check('понял, что гладят', 'жест: гладят' in journal()); check('гладят — стоит на месте', abs(g[0]-p[0]) + abs(g[1]-p[1]) < 30, f'{p} → {g}'); time.sleep(1)
    cmd('BALL'); time.sleep(1.5); shot('22_ball'); check('клубок появился', len(frames()) > 1, frames()); time.sleep(8); shot('23_ball')
    cmd('BALL_OFF'); time.sleep(1); w = p[2]-p[0]; check('клубок убран', not [f for f in frames() if abs((f[2]-f[0]) - w * .48) < 6], frames())
    pull(r, 'play')

def part_gags():
    show('input keyevent KEYCODE_HOME'); r = rec('gags', 75); time.sleep(1); seen = []
    for i in range(5):
        cmd('GAG'); time.sleep(1.2); n = re.findall(r'прикол: (\w+)', journal()); seen = n
        for k in range(4): shot(f'50_{len(n)}_{n[-1] if n else "none"}_{k}'); time.sleep(1.1)
        time.sleep(5)
    check('показал все пять приколов', len(set(seen)) == 5, seen); check('питомец на месте', pet() is not None, pet()); pull(r, 'gags')
    # взяли на руки посреди прикола — не застревает
    cmd('GAG'); time.sleep(1.5); p = pet(); cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2; sh(f'input swipe {cx} {cy} {cx} {cy} 900'); time.sleep(2); a = pet(); time.sleep(12); check('после захвата живёт дальше', pet() is not None and pid() != '', f'{a} → {pet()}')

def part_alone():
    show('input keyevent KEYCODE_HOME'); r = rec('alone', 75); pos = []
    for i in range(20): time.sleep(3); pos.append(pet()); i % 2 or shot(f'30_alone_{i:02d}')
    check('сам себя занимает', len(set(pos)) > 4, f'разных мест {len(set(pos))} за минуту'); pull(r, 'alone')
    say('процессор:', sh(f'top -b -n 3 -d 2 -p {pid()} | grep pomogayka | tail -1')); say(sh(f'dumpsys meminfo {PKG} | grep "TOTAL PSS"'))

def part_alive():
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(4); check('кнопка «Показать»', tap_text('Показать')); time.sleep(2); a = pid()
    sh('input keyevent KEYCODE_HOME'); time.sleep(1)
    m = re.search(r'Task\{\w+ #(\d+)[^\n]*pomogayka', sh('dumpsys activity recents')); check('задача найдена', bool(m))
    if m: sh(f'am stack remove {m.group(1)}')
    time.sleep(5); check('живёт после смахивания из недавних', bool(pid()) and pet() is not None, f'{a} → {pid()}')
    a = pid(); sh(f'kill -9 {a}'); t = time.time(); time.sleep(1)
    while time.time() - t < 60 and not (pid() not in ('', a) and pet()): time.sleep(1)
    check('вернулся сам после закрытия процесса', pid() not in ('', a) and pet() is not None, f'{a} → {pid()}, через {time.time()-t:.0f} с'); shot('40_back')
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(3); sh('input swipe 900 1900 900 900 300'); time.sleep(1); shot('41_app_why')

try: globals()['part_' + PART]()
except Exception as e: check('сценарий прошёл до конца', False, repr(e))
say('ЖУРНАЛ ПИТОМЦА'); [say('  >', l[6:]) for l in sh('logcat -d -v time -s Pomogayka:I').splitlines()[-60:]]
say('  > ввод:', sh('dumpsys input | grep -iE "pomogayka|FocusedWindow" | head -8'))
c = sh('logcat -d -b crash,main | grep -E "FATAL EXCEPTION|AndroidRuntime|ANR in com.teamcargo" | head -40')
open('try/logcat.txt', 'w').write(sh('logcat -d | grep -iE "pomogayka|AndroidRuntime" | tail -400'))
check('без падений', PKG not in c and 'FATAL' not in c, c[:1500])
say('ИТОГ:', 'всё хорошо' if not bad else 'проблемы: ' + ', '.join(bad))
sys.exit(1 if bad else 0)
