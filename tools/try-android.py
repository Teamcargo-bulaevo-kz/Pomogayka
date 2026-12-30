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
def dump():
    """Что на экране. Старый файл стирается: если снимок не вышел (экран не успокоился), прошлый не сойдёт за новый."""
    for _ in range(5):
        x = sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml')
        if '<?xml' in x: return x[x.index('<?xml'):]
        time.sleep(.7)
    say('dump: не вышел'); return '<hierarchy/>'
def tap_text(t, scrolls=7):
    for _ in range(scrolls + 1):
        x = dump()
        try:
            for n in ET.fromstring(x).iter('node'):
                if t in n.get('text', '') and n.get('clickable') == 'true':
                    a = list(map(int, re.findall(r'\d+', n.get('bounds')))); sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); return True
        except Exception as e: say('dump:', e)
        sh('input swipe 900 1700 900 900 1200'); time.sleep(1)      # медленно: быстрый бросок пролетает мимо кнопок
    return False
def windows():
    """Видимые окна-накладки приложения: {имя: рамка}. Питомец, корзинка, остальное — клубок."""
    out = []
    for w in re.split(r'\n  Window #\d+ ', sh('dumpsys window windows')):
        h = w.split('\n')[0]; n = next((k for k in ('pomogayka-pet', 'pomogayka-basket') if k in h), 'other' if PKG in h and 'APPLICATION_OVERLAY' in w else None)
        m = re.search(r'\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', w)
        if re.search(r' alpha=0(\.0)?[ \n}]', w): continue      # спрятанная корзинка — прозрачное окно
        if n and m and 'mHasSurface=true' in w: out.append((n, tuple(map(int, m.groups()))))
    return out
def frames(): return [f for _, f in windows()]
def pet(): return dict(windows()).get('pomogayka-pet')
def box(): return dict(windows()).get('pomogayka-basket')
def cmd(a): sh(f'am start-foreground-service -n {SVC} -a {PKG}.{a}')
def pid(): return sh(f'pidof {PKG}')
def rec(n, sec): return subprocess.Popen(['adb', 'shell', f'screenrecord --time-limit {sec} --size 540x1140 --bit-rate 3000000 /sdcard/{n}.mp4'])
def pull(p, n): p.wait(); time.sleep(1); subprocess.run(['adb', 'pull', f'/sdcard/{n}.mp4', f'try/{n}.mp4'], capture_output=True)

subprocess.run(['adb', 'root'], capture_output=True); time.sleep(4); subprocess.run(['adb', 'wait-for-device'])
subprocess.run(['adb', 'install', '-r', '-g', 'app-release.apk'], check=True)
# на медленном эмуляторе после загрузки зависают чужие программы, и сообщение «не отвечает» закрывает весь экран: прячем его, но кто завис — пишем в отчёт
sh('settings put global hide_error_dialogs 1')
say('экран перед началом:', sh('dumpsys window | grep -E "mCurrentFocus|Not Responding|Application Error" | sort -u | head -4'), '| зависали:', sh('logcat -d -b all | grep -o "ANR in [a-zA-Z0-9._]*" | sort | uniq -c'))
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow'); sh('logcat -c')

def nodes():
    """Переключатели на экране: (название, включён, рамка)."""
    x = dump()
    try: return [(n.get('content-desc'), n.get('checked') == 'true', list(map(int, re.findall(r'\d+', n.get('bounds'))))) for n in ET.fromstring(x).iter('node') if n.get('checkable') == 'true']
    except Exception as e: say('dump:', e); return []
MASTER = 'Питомец на экране'
def master(on):
    """Большой выключатель наверху: привести в нужное положение."""
    for _ in range(4):
        m = next((n for n in nodes() if n[0] == MASTER), None)
        if m and m[1] == on: return True
        if m: b = m[2]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
        time.sleep(1.5)
    return False
def part_app():
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(5); shot('01_app')
    check('выключатель включает', master(True)); time.sleep(3); shot('02_shown')
    check('питомец на экране', pet() is not None, pet()); time.sleep(9); low = 0
    for i in range(12): p = pet(); low = max(low, p[3] if p else 9999); time.sleep(1.5); i % 4 or shot(f'02_yard_{i}')
    check('гуляет по полянке, кнопки не закрывает', low < 800, f'ниже всего {low}')
    for t, n in (('Котик', 'cat'), ('Собачка', 'dog'), ('Лисёнок', 'fox')):
        check(f'выбор «{t}»', tap_text(t, 0)); time.sleep(3); shot('03_' + n)
    for t in ('Огонёк', 'Рыжик', 'Погладить', 'Прикол', 'Полазить', 'Как себя ведёт', 'Игривый', 'Включить всё', 'Выключить всё'):
        check(f'кнопка «{t}»', tap_text(t)); time.sleep(1)
    check('выключатель выключает', master(False)); time.sleep(3); shot('05_off'); check('пошёл в корзинку', 'в корзинку' in journal())
    t = time.time()
    while time.time() - t < 35 and frames(): time.sleep(1)
    check('выключен: на экране никого', not frames(), f'через {time.time()-t:.0f} с'); shot('06_asleep'); check('включается снова', master(True)); time.sleep(8); check('вернулся', pet() is not None, pet())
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
    # палец сразу гладит: полежит без движения полсекунды — это уже «взяли на руки»
    sh(ev); p = pet(); sh(ev.split('; ', 1)[1]); time.sleep(.7); g = pet(); shot('21_stroke'); sh(f'input motionevent UP {cx} {cy}')
    check('понял, что гладят', 'жест: гладят' in journal()); check('гладят — стоит на месте', abs(g[0]-p[0]) + abs(g[1]-p[1]) < 30, f'{p} → {g}'); time.sleep(1)
    cmd('BALL'); time.sleep(1.5); shot('22_ball'); check('клубок появился', 'other' in dict(windows()), windows()); time.sleep(8); shot('23_ball')
    cmd('BALL_OFF'); time.sleep(1); w = p[2]-p[0]; check('клубок убран', not [f for f in frames() if abs((f[2]-f[0]) - w * .48) < 6], frames())
    pull(r, 'play')

def part_gags():
    show('input keyevent KEYCODE_HOME'); r = rec('gags', 75); time.sleep(1); seen = []
    for i in range(6):
        cmd('GAG'); time.sleep(1.2); n = re.findall(r'прикол: (\w+)', journal()); seen = n
        for k in range(4): shot(f'50_{len(n)}_{n[-1] if n else "none"}_{k}'); time.sleep(1.1)
        time.sleep(5)
    check('показал все приколы и повадки', len(set(seen)) == 6, seen); check('питомец на месте', pet() is not None, pet()); pull(r, 'gags')
    # взяли на руки посреди прикола — не застревает
    cmd('GAG'); time.sleep(1.5); p = pet(); cx, cy = (p[0]+p[2])//2, (p[1]+p[3])//2; sh(f'input swipe {cx} {cy} {cx} {cy} 900'); time.sleep(2); a = pet(); time.sleep(12); check('после захвата живёт дальше', pet() is not None and pid() != '', f'{a} → {pet()}')

def press(x, y): return ((x[0] + x[2]) // 2, (x[1] + x[3]) // 2 + (x[3] - x[1]) // 8) if y is None else (x, y)
def finger(kind, x, y): sh(f'input motionevent {kind} {int(x)} {int(y)}')
def carry(to, wait=.8):
    """Взять питомца пальцем, поднять в середину экрана, отнести в точку to() и отпустить."""
    for _ in range(20):
        p = pet(); time.sleep(.4)
        if p and p == pet(): break
    x, y = press(p, None); finger('DOWN', x, y); time.sleep(.8)
    for k in range(1, 5): finger('MOVE', x + (540 - x) * k / 4, y + (1000 - y) * k / 4)
    t = time.time()
    while time.time() - t < 6 and not box(): time.sleep(.2)
    say('  > корзинка:', box(), 'питомец:', pet(), f'через {time.time()-t:.1f} с'); shot('60_carry'); b = to()
    if b:
        for k in range(1, 5): finger('MOVE', 540 + (b[0] - 540) * k / 4, 1000 + (b[1] - 1000) * k / 4)
    time.sleep(wait); shot('61_over'); finger('UP', *(b or (540, 1000)))
def center(r): return press(r, None) if r else None

def part_basket():
    show('input keyevent KEYCODE_HOME'); r = rec('basket', 75); time.sleep(1)
    carry(lambda: center(box())); t = time.time()
    check('понял: в корзинку', 'в корзинку' in journal())
    time.sleep(2.5); shot('62_in'); time.sleep(5); shot('63_sleeps'); check('10 секунд ещё спит в корзинке', pet() is not None, f'{time.time()-t:.0f} с')
    # вытащили спящего: просыпается и остаётся
    carry(lambda: None, .3); time.sleep(3); check('вытащили из корзинки — не пропал', pet() is not None and 'убран' not in journal()); check('корзинка спряталась', box() is None, box())
    time.sleep(3); carry(lambda: center(box())); t = time.time(); time.sleep(10); check('второй раз: спит', pet() is not None)
    while time.time() - t < 30 and pet(): time.sleep(.5)
    check('пропал вместе с корзинкой', not frames(), f'через {time.time()-t:.0f} с'); pull(r, 'basket')
    time.sleep(1); n = sh('dumpsys notification --noredact | grep -A25 "pkg=' + PKG + '" | grep -iE "android.title|actions|Позвать" | head -6'); check('в шторке кнопка «Позвать»', 'Позвать' in n, n)
    check('ничего не работает в фоне', 'ServiceRecord' not in sh(f'dumpsys activity services {PKG} | grep FloatingAssistant'))
    sh(f'am kill {PKG}; kill -9 {pid() or 0}'); time.sleep(8); check('убранный сам не возвращается', pet() is None)
    r = rec('call', 20); time.sleep(1); sh('cmd statusbar expand-notifications'); time.sleep(2); shot('64_shade')
    check('нажали «Позвать» в шторке', tap_text('Позвать', 0) or tap_text('спит в корзинке', 0)); time.sleep(1.5); sh('cmd statusbar collapse'); shot('65_wakes'); time.sleep(3); shot('66_yawns'); time.sleep(5); shot('67_out')
    check('проснулся и вылез', pet() is not None and 'вылезает из корзинки' in journal(), pet()); time.sleep(2); check('корзинка пропала', box() is None, box()); pull(r, 'call')

def part_owner():
    sh(f'settings put secure enabled_accessibility_services {PKG}/.ScreenLinesService; settings put secure accessibility_enabled 1')
    sh(f'am start-foreground-service -n {SVC}'); time.sleep(3); H = 2280
    def corner(): p = pet(); return bool(p) and p[3] > H * .8 and (p[0] < 60 or p[2] > 1020)
    def busy(what, act, name, tries=9):
        for _ in range(tries):
            act(); time.sleep(.25)
            if f'вместе с хозяином — {what}' in journal(): break
        ok = f'вместе с хозяином — {what}' in journal(); check(name, ok)
        n = 0        # пока листают, сидит в уголке; перестали — уходит, поэтому место смотрим по ходу дела
        while what == 'scroll' and ok and n < 6 and not corner(): act(); n += 1
        if what == 'scroll': check('сидит у нижнего угла', corner(), pet())
        for _ in range(2 if act is feed else 8): act(); time.sleep(.25)
        shot('70_' + what); say('  место:', pet()); return ok
    r = rec('owner', 100); n = [0]
    # листаем чужую программу: в своей он просто гуляет по полянке
    files = lambda: sh('am start -a android.intent.action.VIEW_DOWNLOADS')
    sh('mkdir -p /sdcard/Download; for i in $(seq 100 160); do echo x > /sdcard/Download/file_$i.txt; done'); files(); time.sleep(9); shot('69_files')
    def swipe():
        # листаем мимо питомца: попадёшь по нему — это уже «отодвинули», и он в уголок не пойдёт
        n[0] += 1; p = pet(); x = 1000 if p and p[0] < 540 else 80; sh(f'input swipe {x} 1500 {x} 900 250' if n[0] % 4 < 2 else f'input swipe {x} 900 {x} 1500 250')
    def feed():      # лента: несколько движений подряд, без пауз на команды
        p = pet(); x = 1000 if p and p[0] < 540 else 80; sh(f'for i in 1 2; do input swipe {x} 1500 {x} 900 250; sleep 0.5; done; for i in 1 2; do input swipe {x} 900 {x} 1500 250; sleep 0.5; done')
    busy('scroll', feed, 'листают — садится в уголок и следит')
    time.sleep(14); sh('am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact'); time.sleep(5); shot('71_contact')
    for t in ('Cancel', 'CANCEL', 'Skip'): tap_text(t, 0)
    for _ in range(6):
        m = re.search(r'EditText[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump())
        if m: break
        time.sleep(2)
    shot('71_contact'); check('есть куда печатать', bool(m))
    if m: a = list(map(int, m.groups())); sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}')
    time.sleep(4); busy('type', lambda: sh('input text a'), 'печатают — подошёл посмотреть', 45); shot('71_peek')
    t = time.time(); sat = lambda: re.search('вместе с хозяином — type(?!, подошёл)', journal())
    while time.time() - t < 60 and not sat(): sh('input text a'); time.sleep(.3)
    check('печатают — сел печатать вместе', bool(sat()), f'через {time.time()-t:.0f} с'); time.sleep(.5)
    for _ in range(6): sh('input text a'); time.sleep(.25)
    shot('71_types')
    sh('input keyevent KEYCODE_BACK; input keyevent KEYCODE_HOME'); time.sleep(8); cmd('WATCH'); time.sleep(9); shot('72_video'); check('кино — смотрит', 'вместе с хозяином — video' in journal()); cmd('WATCH'); time.sleep(4)
    pull(r, 'owner')

    # читает: перелистывает не спеша
    files(); time.sleep(6)
    for _ in range(14):
        swipe(); time.sleep(4.2)
        if 'вместе с хозяином — read' in journal(): break
    check('читают — достаёт книжку', 'вместе с хозяином — read' in journal()); time.sleep(4); shot('73_read')

SWITCHES = ('Звуки', 'Характер и память', 'Растёт', 'Забота', 'Игры', 'Наряды', 'Второй зверёк', 'Напоминания', 'Чувствует телефон')
def lesson():
    """Идёт ли урок — по записи самого приложения: в списке будильников остаются и прошлые звонки."""
    m = re.search(r'r_lesson_end">(\d+)<', sh(f'cat /data/data/{PKG}/shared_prefs/pet_prefs.xml')); return bool(m) and int(m.group(1)) > int(sh('date +%s')) * 1000
def start_lesson(scrolls):
    for _ in range(6):      # питомец или друг может стоять прямо на кнопке — тогда касание достанется ему
        tap_text('Начать урок', scrolls); time.sleep(1)
        if lesson(): return
        sh('input swipe 900 1000 900 1500 1200'); time.sleep(3)
def part_extras():
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(5); master(True); time.sleep(9); seen = {}
    for i in range(9):
        for d, on, _ in nodes():
            if d in SWITCHES: seen.setdefault(d, on)
        if len(seen) == 9: break
        sh('input swipe 900 1500 900 900 400'); time.sleep(1)
    check('девять переключателей, все выключены', set(seen) == set(SWITCHES) and not any(seen.values()), seen); shot('80_all_off')
    for _ in range(9): sh('input swipe 900 950 900 2000 200')
    time.sleep(1); on = {}
    for i in range(45):
        for d, state, b in nodes():
            p = pet() or (0, 0, 0, 0); X, Y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
            # питомец может сидеть прямо на переключателе — тогда касание достанется ему
            if d not in SWITCHES or d in on or not (800 < Y < 2050) or (p[0] - 60 < X < p[2] + 60 and p[1] - 60 < Y < p[3] + 60): continue
            sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.2)
            state = dict((q[0], q[1]) for q in nodes()).get(d, False)
            if not state: continue
            on[d] = state; shot(f'81_{len(on)}'); break      # появились настройки — всё сдвинулось, смотрим заново
        else: sh('input swipe 900 1500 900 1000 400'); time.sleep(1)
        if len(on) == 9: break
    check('все девять включаются', len(on) == 9 and all(on.values()), on); check('друг пришёл', 'друг пришёл' in journal())
    start_lesson(6); check('таймер запускается', lesson()); shot('82_timer'); check('будильник стоит', PKG in sh(f'dumpsys alarm | grep -A3 "TIMER" | head -8') or 'TIMER' in sh('dumpsys alarm | grep pomogayka | head -20'))
    sh('input keyevent KEYCODE_HOME'); time.sleep(4); shot('83_two'); check('два окна: питомец и друг', 'pomogayka-friend' in sh('dumpsys window windows'))
    # таймер дозвонил, пока питомец на экране
    sh('settings put global auto_time 0'); sh('date @$(($(date +%s) + 1530))'); t = time.time()      # сперва бросает своё занятие, на это уходит несколько секунд
    while time.time() - t < 10 and 'сценка: note' not in journal(): time.sleep(.5)
    check('таймер: принёс записку', 'сценка: note' in journal(), f'через {time.time()-t:.0f} с'); time.sleep(4.5); shot('84_note')
    # ...и пока он в корзинке
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(3)
    start_lesson(3)
    check('таймер запущен снова', lesson()); cmd('BASKET'); time.sleep(24); check('убран', pet() is None); check('друг тоже ушёл', not frames(), frames())
    sh('date @$(($(date +%s) + 1530))'); time.sleep(8); n = sh('dumpsys notification --noredact | grep -i "android.title" | head'); check('таймер в корзинке: уведомление', 'Время вышло' in n, n); check('корзинка не разбужена', pet() is None)

def part_scenes():
    keys = 'f_sound f_memory f_care f_games f_outfit f_friend f_remind f_device'.split()
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(3); sh(f'am force-stop {PKG}'); d = f'/data/data/{PKG}/shared_prefs'
    xml = '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>' + ''.join(f'<string name="{k}">1</string>' for k in keys) + '<string name="o_head">cap</string></map>'
    sh(f"mkdir -p {d}; echo '{xml}' > {d}/pet_prefs.xml; chown -R $(stat -c %u:%g /data/data/{PKG}) {d}; chmod 660 {d}/pet_prefs.xml; restorecon -R {d}")
    sh('dumpsys battery unplug; dumpsys battery set level 60'); show('input keyevent KEYCODE_HOME'); r = rec('scenes', 175); time.sleep(1); check('друг пришёл', 'друг пришёл' in journal())
    def scene(a, name, sec, shots=3, act=None):
        k = journal().count(f'сценка: {name}'); (cmd if a.isupper() else sh)(a); time.sleep(1.2)
        for i in range(shots):
            time.sleep(sec / shots); shot(f'90_{name}_{i}')
            if act: act()
        check(f'сценка {name}', journal().count(f'сценка: {name}') > k)
    def poke(): p = pet(); x, y = press(p, None); sh(f'input tap {x} {y}')
    scene('FEED', 'food', 12); time.sleep(5); scene('BATH', 'bath', 9, act=lambda: sh('input swipe {0} {1} {2} {1} 500'.format(*(lambda c: (c[0]-60, c[1], c[0]+60))(press(pet(), None))))); time.sleep(8)
    scene('TAIL', 'tail', 5); time.sleep(6); scene('HIDE', 'hide', 24, 8, poke); time.sleep(25)
    scene('FETCH', 'fetch', 7, 5); cmd('BALL_OFF'); time.sleep(4); scene('BED', 'bed', 12); k = journal().count('касание в сценке'); poke(); time.sleep(1); check('спящего можно разбудить, хоть друг и прижался', journal().count('касание в сценке') > k); time.sleep(8)
    scene('dumpsys battery set ac 1; dumpsys battery set status 2', 'charge', 6, 2); time.sleep(9)
    scene('dumpsys battery set ac 0; dumpsys battery set status 3; dumpsys battery set level 12', 'battery', 9, 2); time.sleep(14); pull(r, 'scenes')
    # потрясли — обиделся; погладили — простил
    for _ in range(5):      # на ходу попасть трудно: тыкаем пачками по пять, пока не обидится
        p = pet(); x, y = press(p, None); sh(f'for i in 1 2 3 4 5 6; do input tap {x} {y}; sleep 0.32; done'); time.sleep(5)
        if 'сценка: sulk' in journal(): break
    shot('91_sulk'); check('обиделся', 'сценка: sulk' in journal()); time.sleep(3)
    pids = sh(f'dumpsys media.audio_flinger | grep -c {pid()}'); say('  звук: дорожек', pids); check('питомец и друг живы', pet() is not None and 'pomogayka-friend' in sh('dumpsys window windows'))
    say('процессор:', sh(f'top -b -n 3 -d 2 -p {pid()} | grep pomogayka | tail -1')); say(sh(f'dumpsys meminfo {PKG} | grep "TOTAL PSS"')); say(sh(f'dumpsys gfxinfo {PKG} | grep -E "Total frames|Janky frames:|th percentile" | head -6')); say('заминок:', sh('logcat -d -s Pomogayka:I | grep -c заминка')); sh('dumpsys battery reset')

def part_life():
    """Три минуты с хозяином, который тыкает в экран: бегает за пальцем, меняет занятия и нигде не засиживается."""
    show('input keyevent KEYCODE_HOME'); r = rec('life', 175); t0 = time.time(); k = 0
    while time.time() - t0 < 200:
        k += 1; p = pet() or (0, 0, 0, 0); x, y = 200 + k * 397 % 700, 600 + k * 531 % 800
        if (k // 12) % 3 < 2 and not (p[0] - 40 < x < p[2] + 40 and p[1] - 40 < y < p[3] + 40): sh(f'input tap {x} {y}')
        time.sleep(1.2); k % 8 or shot(f'95_{k:03d}')
    pull(r, 'life'); J = [l for l in sh('logcat -d -v epoch -s Pomogayka:I').splitlines() if 'занятие' in l or 'сценка' in l or 'засыпает' in l or 'проснулся' in l]
    at = [float(l.split()[0]) for l in J]; gaps = [b - a for a, b in zip(at, at[1:])]; kinds = set(re.sub(r'.*(занятие|сценка)[: ]*', '', l) for l in J)
    check('побежал за пальцем', 'hunt' in journal()); check('занятия разные', len(kinds) >= 6, sorted(kinds)); check('не залипает', bool(gaps) and max(gaps) < 110, f'дольше всего {max(gaps, default=0):.0f} с, занятий {len(J)}')

def part_alone():
    show('input keyevent KEYCODE_HOME'); r = rec('alone', 75); pos = []
    for i in range(20): time.sleep(3); pos.append(pet()); i % 2 or shot(f'30_alone_{i:02d}')
    check('сам себя занимает', len(set(pos)) > 4, f'разных мест {len(set(pos))} за минуту'); pull(r, 'alone')
    say('процессор:', sh(f'top -b -n 3 -d 2 -p {pid()} | grep pomogayka | tail -1')); say(sh(f'dumpsys meminfo {PKG} | grep "TOTAL PSS"')); say(sh(f'dumpsys gfxinfo {PKG} | grep -E "Total frames|Janky frames:|th percentile" | head -6')); say('заминок:', sh('logcat -d -s Pomogayka:I | grep -c заминка'))

def part_alive():
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(4); check('выключатель', master(True)); time.sleep(2); a = pid()
    sh('input keyevent KEYCODE_HOME'); time.sleep(1)
    m = re.search(r'Task\{\w+ #(\d+)[^\n]*pomogayka', sh('dumpsys activity recents')); check('задача найдена', bool(m))
    if m: sh(f'am stack remove {m.group(1)}')
    time.sleep(5); check('живёт после смахивания из недавних', bool(pid()) and pet() is not None, f'{a} → {pid()}')
    a = pid(); sh(f'kill -9 {a}'); t = time.time(); time.sleep(1)
    while time.time() - t < 60 and not (pid() not in ('', a) and pet()): time.sleep(1)
    check('вернулся сам после закрытия процесса', pid() not in ('', a) and pet() is not None, f'{a} → {pid()}, через {time.time()-t:.0f} с'); shot('40_back')
    # обновили приложение — возвращается сам
    a = pid(); subprocess.run(['adb', 'install', '-r', '-g', 'app-release.apk'], capture_output=True); t = time.time()
    while time.time() - t < 40 and not (pid() not in ('', a) and pet()): time.sleep(1)
    check('вернулся после обновления', pet() is not None, f'через {time.time()-t:.0f} с'); time.sleep(3)
    # кнопка в шторке: выключить и включить
    tile = f'{PKG}/.PetTile'; sh(f'cmd statusbar add-tile {tile}'); time.sleep(2); sh('cmd statusbar expand-settings'); time.sleep(3); shot('42_tile'); sh(f'cmd statusbar click-tile {tile}'); time.sleep(3); sh('cmd statusbar collapse'); check('кнопка в шторке выключает', 'в корзинку' in journal())
    t = time.time()
    while time.time() - t < 35 and frames(): time.sleep(1)
    check('спрятался', not frames()); sh('cmd statusbar expand-settings'); time.sleep(2); sh(f'cmd statusbar click-tile {tile}'); time.sleep(2); sh('cmd statusbar collapse'); time.sleep(7); check('кнопка в шторке включает', pet() is not None); shot('43_tile_on')
    sh(f'am start -n {PKG}/.MainActivity'); time.sleep(3); sh('input swipe 900 1900 900 900 300'); time.sleep(1); shot('41_app_why')

try: globals()['part_' + PART]()
except Exception as e: check('сценарий прошёл до конца', False, repr(e))
hung = sh('logcat -d -b all | grep -o "ANR in [a-zA-Z0-9._]*" | sort | uniq -c'); say('зависали за время проверки:', hung or 'никто', '| в фокусе:', sh('dumpsys window | grep mCurrentFocus | head -1')); check('сам не завис', PKG not in hung)
say('ЖУРНАЛ ПИТОМЦА'); [say('  >', l) for l in [l[6:] for l in sh('logcat -d -v time -s Pomogayka:I').splitlines() if 'заминка' not in l][-110:]]
say('  > ввод:', sh('dumpsys input | grep -iE "pomogayka|FocusedWindow" | head -8'))
c = sh('logcat -d -b crash,main | grep -E "FATAL EXCEPTION|AndroidRuntime|ANR in com.teamcargo" | head -40')
open('try/logcat.txt', 'w').write(sh('logcat -d | grep -iE "pomogayka|AndroidRuntime" | tail -400'))
check('без падений', PKG not in c and 'FATAL' not in c, c[:1500])
say('ИТОГ:', 'всё хорошо' if not bad else 'проблемы: ' + ', '.join(bad))
sys.exit(1 if bad else 0)
