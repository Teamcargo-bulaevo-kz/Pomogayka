"""Одинаково ли старая и новая сборки понимают толчок пальцем: python3 tools/shove-android.py было.apk стало.apk"""
import re, subprocess, sys, time
PKG = 'com.teamcargo.pomogayka'
def sh(c, t=90): return subprocess.run(['adb', 'shell', c], capture_output=True, text=True, timeout=t).stdout.strip()
def pet():
    m = re.search(r'pomogayka-pet.*?\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', sh('dumpsys window windows'), re.S); return tuple(map(int, m.groups())) if m else None
subprocess.run(['adb', 'root'], capture_output=True); time.sleep(4); subprocess.run(['adb', 'wait-for-device']); sh('settings put global hide_error_dialogs 1')
for _ in range(3):
    for apk in sys.argv[1:]:
        sh(f'pm uninstall {PKG}'); subprocess.run(['adb', 'install', '-g', apk], check=True, capture_output=True)
        sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow; input keyevent KEYCODE_HOME; am start-foreground-service -n {PKG}/.FloatingAssistantService'); time.sleep(12); got = {}; delays = []
        for i in range(10):
            for _ in range(15):
                p = pet(); time.sleep(.4)
                if p and p == pet(): break
            if not p: continue
            x, y = (p[0] + p[2]) // 2, (p[1] + p[3]) // 2; sh('logcat -c'); sh(f'input swipe {x} {y} {x + (60 if x < 540 else -60)} {y} 120'); time.sleep(2.5)
            j = sh('logcat -d -s Pomogayka:I'); g = re.findall(r'жест: ([^,\n]+)', j); k = g[0] if g else 'не дошёл'; got[k] = got.get(k, 0) + 1; delays += map(int, re.findall(r'задержка (\d+) мс', j)); time.sleep(3)
        print(f'{apk:8} толчков 10 → {got} | задержка касаний {sorted(delays)}', flush=True)
