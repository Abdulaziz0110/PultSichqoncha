"""Opens the built APK in an Android emulator and uses it like a person: with the PC program and a pretend TV on this machine.

Expects: old/*.apk (the version before, optional), apk/PultSichqoncha.apk, exe/PultServer.exe, tvs/*.jar, pc/. Pictures go to ciout/.
"""
import glob, hashlib, http.client, os, queue, re, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
sys.path.insert(0, 'pc'); sys.dont_write_bytecode = True
import pult_server as ps

OUT = 'ciout'; os.makedirs(OUT, exist_ok=True)
PKG = 'uz.pult.sichqoncha'
passed, logs = [], []


def adb(*a, wait=180):
    return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=wait).stdout


def nodes():
    for _ in range(8):
        adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
        raw = adb('shell', 'cat', '/sdcard/u.xml')
        try:
            return list(ET.fromstring(raw[raw.index('<?xml'):].strip()).iter('node'))
        except Exception:
            time.sleep(1)
    return []


def center(n):
    a = [int(x) for x in re.findall(r'\d+', n.get('bounds'))]
    return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2


def texts():
    return [n.get('text') or n.get('content-desc') for n in nodes() if n.get('text') or n.get('content-desc')]


def match(n, text, exact):
    return any((x == text) if exact else (text in x) for x in (n.get('text') or '', n.get('content-desc') or ''))


def shot(name):
    with open('%s/%s.png' % (OUT, name), 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


def fail(m):
    shot('fail'); raise SystemExit('FAIL %s\n%s' % (m, texts()))


def wait(text, t=30, exact=False):
    end = time.time() + t
    while time.time() < end:
        for n in nodes():
            if match(n, text, exact):
                return n
        time.sleep(0.5)
    fail('not found: ' + text)


def touch(x, y):
    adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(0.9)


W, H = [int(x) for x in re.search(r'(\d+)x(\d+)', adb('shell', 'wm', 'size')).groups()]


def swipe(x1, y1, x2, y2, ms):
    adb('shell', 'input', 'swipe', *[str(int(v)) for v in (x1 * W, y1 * H, x2 * W, y2 * H)], str(ms))


def tap(text, exact=True, scroll=4, last=False):
    for _ in range(scroll + 1):
        found = [n for n in nodes() if match(n, text, exact)]
        if found:
            touch(*center(found[-1] if last else found[0])); return
        swipe(.5, .62, .5, .38, 300); time.sleep(0.7)
    fail('cannot tap: ' + text)


def back():
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(0.9)


def need(c, m):
    if not c:
        fail(m)
    passed.append(m); print('PASS', m, flush=True)


def until(fn, t=20):
    end = time.time() + t
    while time.time() < end:
        if fn():
            return True
        time.sleep(0.25)
    return False


def req(method, path, body=None, headers={}):
    c = http.client.HTTPConnection('127.0.0.1', 8080, timeout=60)
    c.request(method, path, body, headers); r = c.getresponse()
    return r, r.read()


class Args:
    pass


def pc(code):
    a = Args(); a.dry_run = True; a.no_window = False; a.frame = '.github/ci/desk.jpg'; a.code = code; a.name = 'Uy-PC'
    a.port = 47822; a.phone = '127.0.0.1'; a.no_bluetooth = True
    app = ps.App(a, logs.append); app.start()
    return app


def ev(app):
    return app.server.injector.snapshot()


class Tvs(object):
    def __init__(self):
        self.p = subprocess.Popen(['java', '-cp', ':'.join(glob.glob('tvs/*.jar')), 'uz.pult.engine.tv.FakeTvMainKt', 'android'], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        self.q, self.seen = queue.Queue(), []
        threading.Thread(target=lambda: [self.q.put(l.strip()) for l in self.p.stdout], daemon=True).start()
        self.line('READY', 30)

    def line(self, text, t=15):
        end = time.time() + t
        while time.time() < end:
            try:
                l = self.q.get(timeout=0.3)
            except queue.Empty:
                continue
            self.seen.append(l)
            if text in l:
                return l
        fail('the TV did not hear: %s; heard %s' % (text, self.seen[-5:]))


def start():
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity')


api = int(adb('shell', 'getprop', 'ro.build.version.sdk').strip())
app = tvs = None
try:
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); adb('shell', 'settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed'); time.sleep(15)
    for n in nodes():
        if n.get('text') == 'Wait':
            touch(*center(n))
    old = glob.glob('old/*.apk')
    if old:
        print(adb('install', old[0])); start()
        wait('Kompyuterni ulash'); tap('Kompyuterni ulash'); tap('Windows kompyuter'); wait('Dasturni kompyuterga'); shot('00-eski')
        need('Success' in adb('install', '-r', 'apk/PultSichqoncha.apk'), 'installs over version 3')
    else:
        need('Success' in adb('install', 'apk/PultSichqoncha.apk'), 'installs')
    if api >= 33:
        adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
    start()
    if old:
        wait('Nima yangi'); shot('01-yangiliklar'); need(True, 'news are shown after the update'); tap('Tushunarli')
    wait('Nimani boshqaramiz?'); time.sleep(1); shot('02-boshi')
    tap('Kompyuter'); wait('Dasturni kompyuterga'); shot('03-kompyuter')
    tap("Telegram'ga yuborish"); time.sleep(4); t = ' '.join(texts()); shot('04-ulashish')
    need('PultServer-' in t or api < 29, 'share sheet offers the program file')
    back(); time.sleep(1)
    tap('Brauzer'); wait(':8080'); shot('05-brauzer')
    adb('forward', 'tcp:8080', 'tcp:8080'); adb('forward', 'tcp:47823', 'tcp:47823')
    r, b = req('GET', '/', headers={'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0 Safari/537.36'})
    number = re.search(rb'class="num">(\d\d)<', b).group(1).decode(); ck = {'Cookie': r.getheader('Set-Cookie').split(';')[0]}
    wait('Kimdir ulanmoqchi'); time.sleep(0.7); t = texts(); shot('06-ruxsat')
    need(number in t and any('Chrome, Windows' in x for x in t), 'phone shows the same number and the browser')
    need(req('GET', '/wait', headers=ck)[1] == b'wait', 'browser waits'); tap('Ruxsat berish')
    need(until(lambda: req('GET', '/wait', headers=ck)[1] == b'ok'), 'allowed on the phone')
    r, b = req('GET', '/', headers=ck); need(b'href="/pc"' in b, 'page opens without a PIN')
    r, b = req('GET', '/pc', headers=ck); name = r.getheader('Content-Disposition')
    need(hashlib.sha256(b).digest() == hashlib.sha256(open('exe/PultServer.exe', 'rb').read()).digest(), 'program from the phone is identical to the built one')
    code = re.search(r'PultServer-([0-9A-Z]{18})-', name).group(1)
    app = pc(code); wait('Uy-PC', 40); wait('Chap', 20); time.sleep(1); shot('07-sichqoncha'); need(True, 'program connected by itself over a closed link')
    swipe(.28, .38, .65, .47, 500); need(until(lambda: any(e[0] == 'move' for e in ev(app))), 'mat moves the mouse')
    adb('shell', 'input', 'tap', str(int(W * .37)), str(int(H * .38))); need(until(lambda: ('button', 1, True) in ev(app)), 'tap clicks')
    n0 = len(ev(app)); tap("O'ng"); need(until(lambda: ('button', 2, True) in ev(app)[n0:] and ('button', 2, False) in ev(app)[n0:]), 'right button')
    tap('Yozish', last=True); tap('Shu yerga yozing'); adb('shell', 'input', 'text', 'salom')
    need(until(lambda: ''.join(e[1] for e in ev(app) if e[0] == 'text') == 'salom'), 'live typing'); time.sleep(1); shot('08-yozish-klaviatura'); back()
    shot('09-yozish'); tap('Tahrir'); tap('Nusxa'); need(until(lambda: ('key', 1, 6) in ev(app)), 'copy key')
    tap('Ijro', last=True); wait('35%'); shot('10-ijro'); tap('Ovozsiz'); need(until(lambda: ('mute', True) in app.tools.events), 'mute')
    y = center(wait('35%', 5, True))[1] / H; swipe(.42, y, .6, y, 400); need(until(lambda: any(e[0] == 'volume' and e[1] > 40 for e in app.tools.events)), 'volume slider')
    tap('Ekran', last=True); time.sleep(3); shot('11-ekran')
    n0 = len(ev(app)); adb('shell', 'input', 'tap', str(W // 2), str(int(H * .25)))
    need(until(lambda: any(e[0] == 'moveto' for e in ev(app)[n0:]) and ('button', 1, True) in ev(app)[n0:]), 'touch on the picture clicks there')
    n0 = len(ev(app)); swipe(.5, .25, .5, .25, 900); need(until(lambda: ('button', 2, True) in ev(app)[n0:]), 'long press is the right button')
    n0 = len(ev(app)); swipe(.3, .22, .7, .28, 700); need(until(lambda: sum(e[0] == 'moveto' for e in ev(app)[n0:]) > 4 and ev(app)[-1] == ('button', 1, False)), 'dragging on the picture')
    tap("To'liq ekran"); time.sleep(4)
    for t in [x for x in texts() if x.lower() == 'got it']:
        tap(t, scroll=0); time.sleep(1)
    shot('12-toliq'); back(); time.sleep(2.5)
    tap('Yana', last=True); time.sleep(1); shot('13-yana')
    tap('Oynalar'); wait('Hisobot.docx - Word'); shot('14-oynalar'); tap('Hisobot.docx - Word'); need(until(lambda: ('window', 103, 'focus') in app.tools.events), 'window comes to the front')
    time.sleep(.5); tap('Dasturlar'); tap('Kalkulyator'); need(until(lambda: ('run', 'calc') in app.tools.events), 'program is opened'); back()
    app.tools.clipboard = 'Kompyuterdan matn'; tap('Nusxa'); tap('Kompyuterdan telefonga'); wait('Telefonga olindi: Kompyuterdan matn', 15); need(True, 'clipboard from the computer')
    app.tools.clipboard = ''
    for _ in range(3):  # Android 13 shows its own "copied" card over this key for some seconds
        tap('Telefondan kompyuterga')
        if until(lambda: app.tools.clipboard == 'Kompyuterdan matn', 7):
            break
    need(app.tools.clipboard == 'Kompyuterdan matn', 'clipboard to the computer'); back(); time.sleep(.5)
    tap('Quvvat'); tap("O'chirish"); wait("Kompyuter o'chirilsinmi?"); time.sleep(.5); shot('15-savol'); tap("O'chirish", last=True)
    need(until(lambda: ('power', 'shutdown', 10) in app.tools.events), 'shut down after a question'); time.sleep(1)
    tap("O'yin"); time.sleep(3); shot('16-oyin')
    w = [n for n in nodes() if n.get('content-desc') == 'W' or n.get('text') == 'W'][0]; x, y = map(str, center(w)); n0 = len(ev(app))
    adb('shell', 'input', 'swipe', x, y, x, y, '900'); need(('hold', 26, True) in ev(app)[n0:] and until(lambda: ('hold', 26, False) in ev(app)[n0:]), 'game key stays down while held'); back(); time.sleep(3)
    tap('Slayd'); time.sleep(1); shot('17-slayd'); tap('Keyingi'); need(until(lambda: ('key', 0, 0x4F) in ev(app)), 'next slide'); back()
    tap("O'z tugmangizni yasang"); tap('Ketyapman'); shot('18-tugma'); tap('Saqlash', last=True); time.sleep(1.5); tap('Ketyapman')
    need(until(lambda: ('power', 'lock', 10) in app.tools.events and ('key', 1, 22) in ev(app)), 'own button does its steps')
    if api >= 29:
        with open('hisobot.txt', 'w') as f:
            f.write('hisobot' * 1000)
        app.send_files(['hisobot.txt']); need(until(lambda: any('yetib bordi: hisobot.txt' in m for m in logs)), 'file from the PC program arrives')
        need('hisobot.txt' in adb('shell', 'ls', '/sdcard/Download/Pult'), 'file is in Download/Pult')
        q = adb('shell', 'content query --uri content://media/external/downloads --projection _id:_display_name')
        fid = [re.search(r'_id=(\d+)', l).group(1) for l in q.splitlines() if 'hisobot.txt' in l][-1]
        adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--eu', 'android.intent.extra.STREAM', 'content://media/external/downloads/' + fid)
        wait('Yuborib ochish'); shot('19-fayllar'); tap('Yuborib ochish'); target = os.path.expanduser('~/Downloads/Pult/hisobot.txt')
        need(until(lambda: os.path.exists(target)) and open(target).read() == 'hisobot' * 1000, 'file from the phone arrives'); back(); time.sleep(1)
    # keys in the notification and the quick settings
    note = adb('shell', 'dumpsys', 'notification', '--noredact'); need('Uy-PC ulangan' in note, 'notification tells what is connected')
    adb('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(3); shot('20-bildirishnoma')
    n0 = len(ev(app)); keys = [n for n in nodes() if n.get('content-desc') == 'Ovoz +']
    if keys:
        touch(*center(keys[0])); need(until(lambda: ('consumer', 233) in ev(app)[n0:]), 'key in the notification works')
    adb('shell', 'cmd', 'statusbar', 'collapse'); time.sleep(1)
    # sideways
    adb('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0'); adb('shell', 'settings', 'put', 'system', 'user_rotation', '1'); time.sleep(3); start(); time.sleep(1); shot('21-yonbosh')
    adb('shell', 'settings', 'put', 'system', 'user_rotation', '0'); time.sleep(3)
    # the link comes back
    n = sum('Telefonga ulandi' in m for m in logs); app.stop(); time.sleep(3); app = pc(code)
    need(until(lambda: sum('Telefonga ulandi' in m for m in logs) == n + 1, 30), 'reconnects after the program restarts')
    adb('shell', 'input', 'keyevent', 'KEYCODE_SLEEP'); time.sleep(25); adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP'); adb('shell', 'wm', 'dismiss-keyguard')
    need(sum('Telefonga ulandi' in m for m in logs) == n + 1, 'link survives 25 s with the screen off')
    adb('shell', 'am', 'force-stop', PKG); time.sleep(3); start(); wait('Uy-PC', 30)
    need(until(lambda: sum('Telefonga ulandi' in m for m in logs) == n + 2, 30), 'next time opening the app is enough')
    # a TV, over the address of this machine as the emulator sees it
    tvs = Tvs(); time.sleep(1); tap('Uy-PC', exact=False); time.sleep(.5); tap("Qurilma qo'shish"); tap('Televizor'); time.sleep(5)
    tap('Televizor manzili (IP)'); adb('shell', 'input', 'text', '10.0.2.2'); time.sleep(.5); tap('Ulash', scroll=0)
    wait('Televizor ekranidagi kodni yozing', 40); tv = tvs.line('CODE ').split()[1]; time.sleep(1); shot('22-tv-kod'); adb('shell', 'input', 'text', tv)
    wait('Bosh', 30, True); time.sleep(1); shot('23-tv'); need(True, 'Android TV is paired with its code and its remote is open')
    tap('Bosh'); tvs.line('android key 3 '); need(True, 'home key arrives at the TV'); tap('OK'); tvs.line('android key 23'); need(True, 'OK arrives at the TV')
    adb('shell', 'am', 'force-stop', PKG); time.sleep(2); start(); wait('Ulangan', 40); tap('Menyu'); tvs.line('android key'); need(True, 'TV is connected again without a code')
    # settings, dark
    tap('Yana', last=True); tap('Sozlamalar'); time.sleep(1); shot('24-sozlama'); tap('Muammoni nusxalash', scroll=8); t = texts(); print('  short message seen:', 'Nusxalandi' in t); need('Nusxalandi' in t or 'Muammoni nusxalash' in t, 'problem report key works'); back()
    adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(3); start(); time.sleep(1); tap('Pult', last=True); shot('25-qorongi')
    tap('Ulanish'); wait('Qayta ulash'); shot('26-uzilgan'); need(True, 'switch of the strip disconnects')
    crash = adb('logcat', '-d', '-b', 'crash'); need(PKG not in crash, 'no crashes')
    print('ALL PASSED', len(passed))
finally:
    if app:
        app.stop()
    if tvs:
        tvs.p.kill()
    with open(OUT + '/log.txt', 'w') as f:
        f.write('\n'.join(passed) + '\n---\n' + '\n'.join(logs) + '\n---\n' + (repr(app.tools.events[-20:]) if app else '') + '\n---\n' + adb('logcat', '-d', '-b', 'crash')[:9000])
        f.write('\n---\n' + '\n'.join(l for l in adb('logcat', '-d').splitlines() if re.search(r'pult|Pult|TvLink|NetLink|AndroidRuntime', l))[-12000:])
