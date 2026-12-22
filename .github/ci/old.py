import subprocess, time, sys, os
def adb(*a): return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=180).stdout
time.sleep(15); print(adb('install', [os.path.join('apk', f) for f in os.listdir('apk')][0]))
print(adb('shell', 'am', 'start', '-W', '-n', 'uz.pult.sichqoncha/.ui.MainActivity')); time.sleep(8)
crash = adb('logcat', '-d', '-b', 'crash'); top = adb('shell', 'dumpsys activity activities')
os.makedirs('ciold', exist_ok=True); open('ciold/old.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
good = 'uz.pult.sichqoncha' not in crash and 'uz.pult.sichqoncha/.ui.MainActivity' in top
open('ciold/old.txt', 'w').write(('PASS Android 8.1 start' if good else 'FAIL') + '\n' + crash[-3000:]); print('RESULT', good); sys.exit(0 if good else 1)
