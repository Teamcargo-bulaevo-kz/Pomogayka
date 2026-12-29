"""Играет с питомцем на эмуляторе: кнопки, глажка, «отодвинули», клубок, лазанье, выживание. Итог — папка try/."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
PKG = 'com.teamcargo.pomogayka'; SVC = PKG + '/.FloatingAssistantService'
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
subprocess.run(['adb', 'install', '-r', '-g', 'app/build/outputs/apk/debug/app-debug.apk'], check=True)
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow'); sh('logcat -c')
sh(f'am start -n {PKG}/.MainActivity'); time.sleep(5); shot('01_app')
check('кнопка «Показать» нажимается', tap_text('Показать')); time.sleep(3); shot('02_shown')
check('питомец на экране', pet() is not None, pet())
for t in ('Котик', 'Собачка', 'Лисёнок'):
    check(f'выбор «{t}»', tap_text(t, 0)); time.sleep(3); shot('03_' + {'К': 'cat', 'С': 'dog', 'Л': 'fox'}[t[0]])
sh('input swipe 900 1900 900 400 300'); time.sleep(1); shot('04_app_down')
check('служба полосок включается', True, sh(f'settings put secure enabled_accessibility_services {PKG}/.ScreenLinesService; settings put secure accessibility_enabled 1'))
time.sleep(2); check('служба полосок работает', 'ScreenLinesService' in sh('dumpsys accessibility | grep -A8 "Bound services"'))
sh('am start -a android.settings.SETTINGS'); time.sleep(4)

r = rec('climb', 75); time.sleep(1); cmd('CLIMB'); pos = set()
for i in range(12): time.sleep(5); f = pet(); pos.add(f); shot(f'10_climb_{i:02d}')
check('лазает: меняет место', len(pos) > 4, sorted(p for p in pos if p)); pull(r, 'climb')

r = rec('play', 80); time.sleep(1)
cmd('PET'); time.sleep(2.5); shot('20_pet'); time.sleep(4)
p = pet(); cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2
sh(f'input swipe {cx} {cy} {cx+(60 if cx < 540 else -60)} {cy} 120'); t0 = time.time(); time.sleep(2.5); q = pet(); shot('21_shoved')
away = lambda q: ((q[0]-p[0])**2 + (q[1]-p[1])**2) ** .5 / (p[2]-p[0])
check('отодвинули — ушёл', away(q) > 0.8, f'на {away(q):.1f} ширины')
near = 9
while time.time() - t0 < 5: near = min(near, away(pet())); time.sleep(.3)
check('5 секунд не возвращается', near > 0.6, f'ближе всего {near:.1f}')
n0 = len(frames()); cmd('BALL'); time.sleep(1.5); shot('22_ball'); check('клубок появился', len(frames()) > n0); time.sleep(10); shot('23_ball')
cmd('BALL_OFF'); time.sleep(1); check('клубок убран', len([f for f in frames() if f[2]-f[0] < 200]) == 0, frames())
time.sleep(1); p = pet(); cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2
sh(f'input swipe {cx} {cy} {cx} {cy} 2500 & sleep 1; echo'); shot('24_carry'); time.sleep(3)
pull(r, 'play')

r = rec('alone', 150); pos = []
for i in range(28): time.sleep(5); pos.append(pet()); i % 2 or shot(f'30_alone_{i:02d}')
check('сам себя занимает', len(set(pos)) > 5, f'разных мест {len(set(pos))} за 140 с'); pull(r, 'alone')
say('процессор, % одного ядра:', sh(f'top -b -n 3 -d 2 -p {pid()} | grep pomogayka | tail -1')); say(sh(f'dumpsys meminfo {PKG} | grep "TOTAL PSS"'))
a = pid(); sh(f'am start -n {PKG}/.MainActivity'); time.sleep(2); sh('input keyevent KEYCODE_HOME')
task = re.search(r'taskId=(\d+)[^\n]*pomogayka|#(\d+)[^\n]*pomogayka', sh('am stack list; dumpsys activity recents')); say('задача:', task and task.group(0)[:80])
if task: sh(f'am stack remove {task.group(1) or task.group(2)}; cmd activity task remove {task.group(1) or task.group(2)}')
time.sleep(5); check('живёт после смахивания из недавних', bool(pid()) and pet() is not None, f'{a} → {pid()}')
sh(f'kill -9 {pid()}'); time.sleep(25); check('вернулся после того, как телефон закрыл процесс', bool(pid()) and pet() is not None, pid()); shot('40_back')
sh(f'am start -n {PKG}/.MainActivity'); time.sleep(3); sh('input swipe 900 1900 900 900 300'); time.sleep(1); shot('41_app_why')
c = sh('logcat -d -b crash,main | grep -E "FATAL EXCEPTION|AndroidRuntime|ANR in com.teamcargo" | head -40')
open('try/logcat.txt', 'w').write(sh('logcat -d | grep -iE "pomogayka|AndroidRuntime" | tail -400'))
check('без падений', PKG not in c and 'FATAL' not in c, c[:1500])
say('ИТОГ:', 'всё хорошо' if not bad else 'проблемы: ' + ', '.join(bad))
