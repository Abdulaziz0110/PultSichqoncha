import http.client, os, re, subprocess, sys, time, hashlib, xml.etree.ElementTree as ET
OUT = 'ciout'; os.makedirs(OUT, exist_ok=True)
PKG = 'uz.pult.sichqoncha'; ok = []
def adb(*a, check=False):
    return subprocess.run(['adb', *a], capture_output=True, text=True, check=check, timeout=120).stdout
def nodes():
    for _ in range(6):
        adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
        raw = adb('shell', 'cat', '/sdcard/u.xml')
        try: return [n for n in ET.fromstring(raw[raw.index('<?xml'):].strip()).iter('node')]
        except Exception: time.sleep(1)
    return []
def center(n):
    a = [int(x) for x in re.findall(r'\d+', n.get('bounds'))]; return (a[0]+a[2])//2, (a[1]+a[3])//2
def texts(): return [n.get('text') for n in nodes() if n.get('text')]
def wait(text, t=30, exact=False):
    end = time.time()+t
    while time.time() < end:
        for n in nodes():
            x = n.get('text') or ''
            if (x == text) if exact else (text in x): return n
        time.sleep(1)
    shot('fail'); raise SystemExit('NOT FOUND: %s\n%s' % (text, texts()))
def tap(text, exact=True, scroll=4):
    for i in range(scroll+1):
        for n in nodes():
            x = n.get('text') or ''
            if (x == text) if exact else (text in x):
                cx, cy = center(n); adb('shell', 'input', 'tap', str(cx), str(cy)); time.sleep(1.5); return
        adb('shell', 'input', 'swipe', '500', '1500', '500', '900', '400'); time.sleep(1)
    shot('fail'); raise SystemExit('CANNOT TAP: %s\n%s' % (text, texts()))
def shot(name):
    with open('%s/%s.png' % (OUT, name), 'wb') as f: f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def passed(m): ok.append(m); print('PASS', m, flush=True)
def need(c, m):
    if not c: shot('fail'); raise SystemExit('FAIL ' + m)
    passed(m)
def req(method, path, body=None, headers={}):
    c = http.client.HTTPConnection('127.0.0.1', 8080, timeout=60); c.request(method, path, body, headers); r = c.getresponse(); return r, r.read()
def pc(*args):
    f = open('pc.log', 'ab'); return subprocess.Popen([sys.executable, '-u', 'pc/pult_server.py', '--dry-run', '--no-bluetooth', '--name', 'Uy-PC', *args], stdin=subprocess.PIPE, stdout=f, stderr=f)
def log(): return open('pc.log', errors='replace').read()
def until(fn, t=20):
    end = time.time()+t
    while time.time() < end:
        if fn(): return True
        time.sleep(0.5)
    return False
proc = None
try:
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); time.sleep(20)
    for n in nodes():
        if n.get('text') == 'Wait': adb('shell', 'input', 'tap', *map(str, center(n)))
    adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
    adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity'); wait('Kompyuterga tez ulash'); shot('1-home')
    tap('Kompyuterga tez ulash'); tap('Boshlash'); wait('PIN:'); shot('2-quick')
    t = texts(); pin = [re.search(r'PIN: (\d{4})', x).group(1) for x in t if re.search(r'PIN: \d{4}', x)][0]
    need(any(re.match(r'http://10\.\d+\.\d+\.\d+:8080', x) for x in t), 'address and PIN shown')
    adb('forward', 'tcp:8080', 'tcp:8080'); adb('forward', 'tcp:47823', 'tcp:47823')
    r, b = req('GET', '/'); need(b'4 xonali PIN' in b, 'PIN page')
    r, b = req('POST', '/pin', 'pin=%s' % pin); need(r.status == 303, 'PIN accepted'); ck = {'Cookie': r.getheader('Set-Cookie').split(';')[0]}
    r, b = req('GET', '/', headers=ck); need(b'href="/pc"' in b, 'main page')
    r, b = req('GET', '/pc', headers=ck); name = r.getheader('Content-Disposition'); print(name, len(b))
    need(hashlib.sha256(b).digest() == hashlib.sha256(open('exe/PultServer.exe', 'rb').read()).digest(), 'PC program from phone is identical to the built one')
    code = re.search(r'PultServer-(\d{6})-', name).group(1)
    proc = pc('--code', code, '--phone', '127.0.0.1')
    need(until(lambda: 'Telefonga ulandi' in log()), 'PC program connected to phone by itself')
    wait('Boshqarish'); shot('3-connected')
    tap('Boshqarish'); time.sleep(1)
    adb('shell', 'input', 'swipe', '300', '900', '700', '1100', '500')
    need(until(lambda: "('move'" in log()), 'touchpad moves the mouse'); shot('4-control')
    r, b = req('POST', '/upload?name=dars.txt', b'salom' * 1000, dict(ck, **{'X-Pult': '1'})); need(r.status == 200, 'upload answered')
    need('dars.txt' in adb('shell', 'ls', '/sdcard/Download/Pult'), 'upload stored in Download/Pult')
    q = adb('shell', 'content query --uri content://media/external/downloads --projection _id:_display_name'); print(q)
    fid = [re.search(r'_id=(\d+)', l).group(1) for l in q.splitlines() if 'dars.txt' in l][-1]
    print(adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--eu', 'android.intent.extra.STREAM', 'content://media/external/downloads/' + fid))
    wait('dars.txt'); shot('5-files'); tap('Yuborish va ochish')
    target = os.path.expanduser('~/Downloads/Pult/dars.txt')
    need(until(lambda: os.path.exists(target)) and open(target).read() == 'salom' * 1000, 'file pushed from phone to PC')
    proc.kill(); proc.wait(); time.sleep(3)
    proc = pc('--code', code, '--phone', '127.0.0.1')
    need(until(lambda: log().count('Telefonga ulandi') == 2, 30), 'reconnects after the PC program restarts')
    time.sleep(25); need(log().count('Telefonga ulandi') == 2 and 'Telefon uzildi' not in log().split('Telefonga ulandi')[-1], 'link stays up for 25 s')
    adb('shell', 'input', 'keyevent', 'KEYCODE_SLEEP'); time.sleep(20); adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP'); adb('shell', 'wm', 'dismiss-keyguard')
    need(log().count('Telefonga ulandi') == 2, 'link survives screen off')
    # old direction: phone connects to the PC
    proc.kill(); proc.wait(); adb('forward', '--remove', 'tcp:47823')
    proc = pc('--code', '135790'); adb('shell', 'am', 'force-stop', PKG); adb('shell', 'am', 'start', '-W', '-n', PKG + '/.ui.MainActivity')
    tap('Wi-Fi'); 
    for _ in range(3): adb('shell', 'input', 'swipe', '500', '1600', '500', '500', '400')
    time.sleep(1); e = [n for n in nodes() if n.get('class') == 'android.widget.EditText']
    for n, v in zip(e, ('10.0.2.2', '135790')):
        x, y = center(n); adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(1); adb('shell', 'input', 'text', v); time.sleep(1); 
        adb('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(1)
    tap('Ulanish')
    need(until(lambda: 'Ulandi (tarmoq)' in log()), 'manual Wi-Fi connection still works')
    crash = adb('logcat', '-d', '-b', 'crash'); need(PKG not in crash, 'no crashes')
    print('ALL PASSED', len(ok))
finally:
    if proc: proc.kill()
    open(OUT + '/log.txt', 'w').write('\n'.join(ok) + '\n---\n' + (log()[-6000:] if os.path.exists('pc.log') else '') + '\n---\n' + adb('logcat', '-d', '-b', 'crash')[-6000:])
