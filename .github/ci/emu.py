import hashlib, http.client, os, re, subprocess, sys, time, xml.etree.ElementTree as ET
sys.path.insert(0, 'pc'); sys.dont_write_bytecode = True
import pult_server as ps
OUT = 'ciout'; os.makedirs(OUT, exist_ok=True)
PKG = 'uz.pult.sichqoncha'; ok = []; logs = []
def adb(*a):
    return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=180).stdout
def nodes():
    for _ in range(8):
        adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
        raw = adb('shell', 'cat', '/sdcard/u.xml')
        try: return [n for n in ET.fromstring(raw[raw.index('<?xml'):].strip()).iter('node')]
        except Exception: time.sleep(1)
    return []
def box(n): return [int(x) for x in re.findall(r'\d+', n.get('bounds'))]
def center(n):
    a = box(n); return (a[0]+a[2])//2, (a[1]+a[3])//2
def texts(): return [n.get('text') or n.get('content-desc') for n in nodes() if n.get('text') or n.get('content-desc')]
def match(n, text, exact): 
    for x in (n.get('text') or '', n.get('content-desc') or ''):
        if (x == text) if exact else (text in x): return True
    return False
def shot(name):
    with open('%s/%s.png' % (OUT, name), 'wb') as f: f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def fail(m): shot('fail'); raise SystemExit('FAIL %s\n%s' % (m, texts()))
def wait(text, t=30, exact=False):
    end = time.time()+t
    while time.time() < end:
        for n in nodes():
            if match(n, text, exact): return n
        time.sleep(0.7)
    fail('not found: ' + text)
def touch(x, y): adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(1.2)
def tap(text, exact=True, scroll=5, last=False):
    for i in range(scroll+1):
        found = [n for n in nodes() if match(n, text, exact)]
        if found:
            touch(*center(found[-1] if last else found[0])); return
        adb('shell', 'input', 'swipe', '540', '1500', '540', '900', '300'); time.sleep(0.8)
    fail('cannot tap: ' + text)
def tab(name):
    for i in range(6):
        found = [n for n in nodes() if (n.get('text') == name) and center(n)[1] > 2050]
        if found: touch(*center(found[-1])); return
        d = ('900', '300') if i < 3 else ('300', '900')
        adb('shell', 'input', 'swipe', d[0], '2170', d[1], '2170', '300'); time.sleep(0.8)
    fail('no tab ' + name)
def need(c, m):
    if not c: fail(m)
    ok.append(m); print('PASS', m, flush=True)
def until(fn, t=20):
    end = time.time()+t
    while time.time() < end:
        if fn(): return True
        time.sleep(0.3)
    return False
def req(method, path, body=None, headers={}):
    c = http.client.HTTPConnection('127.0.0.1', 8080, timeout=60); c.request(method, path, body, headers); r = c.getresponse(); return r, r.read()
class Args: pass
def pc(code, port=47822):
    a = Args(); a.dry_run = True; a.no_window = False; a.frame = '.github/ci/desk.jpg'; a.code = code; a.name = 'Uy-PC'; a.port = port; a.phone = '127.0.0.1'; a.no_bluetooth = True
    app = ps.App(a, lambda m: logs.append(m)); app.start(); return app
def ev(app): return app.server.injector.snapshot()
app = None
try:
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); time.sleep(20)
    for n in nodes():
        if n.get('text') == 'Wait': touch(*center(n))
    # upgrade from the published 2.1 with its settings
    print(adb('install', 'old/app-release.apk')); adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity'); time.sleep(4)
    r = adb('install', '-r', [os.path.join('apk', f) for f in os.listdir('apk')][0]); need('Success' in r, 'installs over version 2.1')
    adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity'); wait('Kompyuter ulanmagan'); shot('01-home')
    tap('Kompyuterni ulash'); wait('Nimani boshqarmoqchisiz'); shot('02-connect')
    tap('Windows kompyuter'); wait('Dasturni kompyuterga'); shot('03-quick')
    # way 1: share sheet
    tap('Dasturni yuborish'); time.sleep(4); t = ' '.join(texts()); shot('04-share')
    need('PultServer-' in t, 'share sheet offers the program file'); print(re.findall(r'PultServer-\S+', t)[:2])
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(1.5)
    size = adb('shell', 'run-as', PKG, 'ls') # release build: not allowed, only informational
    # way 2: browser and permission on the phone
    tap('Brauzer'); wait(':8080'); shot('05-browser')
    adb('forward', 'tcp:8080', 'tcp:8080'); adb('forward', 'tcp:47823', 'tcp:47823')
    r, b = req('GET', '/', headers={'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0 Safari/537.36'})
    number = re.search(rb'class="num">(\d\d)<', b).group(1).decode(); ck = {'Cookie': r.getheader('Set-Cookie').split(';')[0]}
    wait('Ruxsat berasizmi'); t = texts(); shot('06-visitor'); need(number in t and any('Chrome, Windows' in x for x in t), 'phone shows the same number and the browser')
    need(req('GET', '/wait', headers=ck)[1] == b'wait', 'browser waits'); tap('Ruxsat berish'); need(until(lambda: req('GET', '/wait', headers=ck)[1] == b'ok'), 'allowed on the phone')
    r, b = req('GET', '/', headers=ck); need(b'href="/pc"' in b, 'page opens without a PIN')
    r, b = req('GET', '/pc', headers=ck); name = r.getheader('Content-Disposition')
    need(hashlib.sha256(b).digest() == hashlib.sha256(open('exe/PultServer.exe', 'rb').read()).digest(), 'program from the phone is identical to the built one')
    code = re.search(r'PultServer-(\d{6})-', name).group(1)
    # the program connects by itself
    app = pc(code); wait('Uy-PC ulandi', 40); shot('07-connected'); need(True, 'program connected by itself')
    sw = [n for n in nodes() if n.get('checkable') == 'true'][0]; touch(*center(sw)); need(until(lambda: ('autostart', True) in app.tools.events), 'start with Windows is switched from the phone')
    tap('Boshqarish'); time.sleep(1)
    adb('shell', 'input', 'swipe', '300', '900', '700', '1100', '500'); need(until(lambda: any(e[0] == 'move' for e in ev(app))), 'touchpad moves the mouse'); shot('08-mouse')
    adb('shell', 'input', 'tap', '400', '900'); need(until(lambda: ('button', 1, True) in ev(app)), 'tap clicks')
    tab('Ekran'); time.sleep(3); shot('09-screen')
    n0 = len(ev(app)); adb('shell', 'input', 'tap', '540', '500'); need(until(lambda: any(e[0] == 'moveto' for e in ev(app)[n0:]) and ('button', 1, True) in ev(app)[n0:]), 'touch on the screen picture clicks there'); print([e for e in ev(app)[n0:]][:3])
    n0 = len(ev(app)); adb('shell', 'input', 'swipe', '540', '500', '540', '500', '900'); need(until(lambda: ('button', 2, True) in ev(app)[n0:]), 'long press is the right button')
    n0 = len(ev(app)); adb('shell', 'input', 'swipe', '300', '450', '800', '600', '700'); need(until(lambda: sum(e[0] == 'moveto' for e in ev(app)[n0:]) > 4 and ev(app)[-1] == ('button', 1, False)), 'dragging on the picture')
    tap("To'liq ekran"); time.sleep(4)
    if any('Got it' in x for x in texts()): tap('Got it', scroll=0); time.sleep(1)
    shot('10-full'); tap('Kichraytirish', scroll=0); time.sleep(3)
    tab('Tezkor'); time.sleep(1); shot('11-quick'); tap('Kalkulyator'); need(until(lambda: ('run', 'calc') in app.tools.events), 'program is opened')
    tap('YouTube'); need(until(lambda: ('run', 'https://www.youtube.com') in app.tools.events), 'site is opened')
    app.tools.clipboard = 'Kompyuterdan matn'; tap('Kompyuterdagi nusxani telefonga'); wait('Telefonga nusxalandi: Kompyuterdan matn', 15); need(True, 'clipboard from the computer')
    app.tools.clipboard = ''; tap('Telefondagi nusxani kompyuterga'); need(until(lambda: app.tools.clipboard == 'Kompyuterdan matn'), 'clipboard to the computer'); shot('12-clip')
    tab('Quvvat'); time.sleep(1); tap('Qulflash'); need(until(lambda: ('power', 'lock', 0) in app.tools.events), 'lock')
    tap("O'chirish"); wait('10 soniyadan'); shot('13-power'); tap('Ha'); need(until(lambda: ('power', 'shutdown', 10) in app.tools.events), 'shut down after a question')
    tap('Vaqtni belgilash'); need(until(lambda: ('power', 'shutdown', 1800) in app.tools.events), 'timer')
    tab("O'yin"); time.sleep(1); shot('14-game'); w = [n for n in nodes() if n.get('text') == 'W'][0]; x, y = map(str, center(w)); n0 = len(ev(app))
    adb('shell', 'input', 'swipe', x, y, x, y, '900'); e = ev(app)[n0:]; need(('hold', 26, True) in e and until(lambda: ('hold', 26, False) in ev(app)[n0:]), 'game key stays down while held')
    tab('Taqdimot'); time.sleep(1); shot('15-slides'); tap('Keyingi'); need(until(lambda: ('key', 0, 0x4F) in ev(app)), 'next slide')
    tab('Media'); time.sleep(1); shot('16-media'); tap('Ijro yoki pauza'); need(until(lambda: ('consumer', 0xCD) in ev(app)), 'play and pause')
    tab('Klaviatura'); time.sleep(1); tap('Shu yerga yozing'); adb('shell', 'input', 'text', 'salom'); need(until(lambda: ''.join(e[1] for e in ev(app) if e[0] == 'text') == 'salom'), 'live typing'); shot('17-keyboard')
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(1)
    # files both ways
    with open('hisobot.txt', 'w') as f: f.write('hisobot' * 1000)
    app.send_files(['hisobot.txt']); need(until(lambda: any('yetib bordi: hisobot.txt' in m for m in logs)), 'file from the PC program arrives')
    need('hisobot.txt' in adb('shell', 'ls', '/sdcard/Download/Pult'), 'file is in Download/Pult')
    q = adb('shell', 'content query --uri content://media/external/downloads --projection _id:_display_name')
    fid = [re.search(r'_id=(\d+)', l).group(1) for l in q.splitlines() if 'hisobot.txt' in l][-1]
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--eu', 'android.intent.extra.STREAM', 'content://media/external/downloads/' + fid)
    wait('Yuborish va ochish'); shot('18-files'); tap('Yuborish va ochish'); target = os.path.expanduser('~/Downloads/Pult/hisobot.txt')
    need(until(lambda: os.path.exists(target)) and open(target).read() == 'hisobot' * 1000, 'file from the phone arrives'); tap("Manzilni ko'rsatish"); time.sleep(2); 
    adb('shell', 'input', 'swipe', '540', '1700', '540', '700', '300'); time.sleep(1); shot('19-files-qr')
    # reconnect
    n = sum('Telefonga ulandi' in m for m in logs); app.stop(); time.sleep(3); app = pc(code); need(until(lambda: sum('Telefonga ulandi' in m for m in logs) == n + 1, 30), 'reconnects after the program restarts')
    adb('shell', 'input', 'keyevent', 'KEYCODE_SLEEP'); time.sleep(25); adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP'); adb('shell', 'wm', 'dismiss-keyguard')
    need(sum('Telefonga ulandi' in m for m in logs) == n + 1, 'link survives 25 s with the screen off')
    # start of the app is enough next time
    adb('shell', 'am', 'force-stop', PKG); time.sleep(3); adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity'); wait('Uy-PC', 30); need(until(lambda: sum('Telefonga ulandi' in m for m in logs) == n + 2, 30), 'next time opening the app is enough')
    time.sleep(1); shot('20-home-on')
    app.stop(); wait('Kompyuterlarim', 40); shot('21-home-saved'); tap('Yoqish'); wait('signali yuborildi'); need(True, 'wake-up signal is sent')
    adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(3); adb('shell', 'input', 'swipe', '540', '900', '540', '1700', '300'); time.sleep(1); shot('22-dark'); wait('Kompyuterlarim'); need(True, 'dark theme switches while running')
    crash = adb('logcat', '-d', '-b', 'crash'); need(PKG not in crash, 'no crashes')
    print('ALL PASSED', len(ok))
finally:
    if app: app.stop()
    open(OUT + '/log.txt', 'w').write('\n'.join(ok) + '\n---\n' + '\n'.join(logs) + '\n---\n' + (repr(app.tools.events[-20:]) if app else '') + '\n---\n' + adb('logcat', '-d', '-b', 'crash')[-6000:])
