#!/usr/bin/env python3
"""Generates the app's own line icons (24x24, 2 px round strokes) as vector drawables: res/drawable/ic_*.xml.
Each icon is a list of parts: ('s', path) is a stroke, ('f', path) is a filled shape."""
import os


def rect(x, y, w, h, r):
    return ('M%g,%g h%g a%g,%g 0 0 1 %g,%g v%g a%g,%g 0 0 1 %g,%g h%g a%g,%g 0 0 1 %g,%g v%g a%g,%g 0 0 1 %g,%g z' % (
        x + r, y, w - 2 * r, r, r, r, r, h - 2 * r, r, r, -r, r, -(w - 2 * r), r, r, -r, -r, -(h - 2 * r), r, r, r, -r))


def circle(x, y, r):
    return 'M%g,%g a%g,%g 0 1 0 %g,0 a%g,%g 0 1 0 %g,0 z' % (x - r, y, r, r, 2 * r, r, r, -2 * r)


def dots(*points):
    return ' '.join('M%g,%g h0.01' % p for p in points)


SPEAKER = 'M3.5,9.5 v5 h3.5 l4.5,3.8 v-12.6 l-4.5,3.8 z'

ICONS = {
    'mouse': [('s', rect(6, 2.5, 12, 19, 6)), ('s', 'M12,6.5 v4')],
    'keyboard': [('s', rect(2, 5.5, 20, 13, 2.5)), ('s', dots((6, 9.5), (10, 9.5), (14, 9.5), (18, 9.5))), ('s', 'M8,14.5 h8')],
    'screen': [('s', rect(2, 3.5, 20, 13.5, 2)), ('s', 'M12,17 v3.5 M8,20.5 h8')],
    'media': [('s', circle(12, 12, 9.5)), ('f', 'M10,8 L16,12 L10,16 Z')],
    'slides': [('s', rect(2.5, 3.5, 19, 12, 1.5)), ('s', 'M8.5,20.5 L12,15.5 L15.5,20.5'), ('s', 'M7,11.5 V10 M12,11.5 V7.5 M17,11.5 V9')],
    'game': [('s', 'M7.5,7 h9 a5.5,5.5 0 0 1 5.4,6.5 l-0.5,2.7 a2.6,2.6 0 0 1 -4.6,1.1 l-1.6,-2.3 h-6.4 l-1.6,2.3 a2.6,2.6 0 0 1 -4.6,-1.1 l-0.5,-2.7 a5.5,5.5 0 0 1 5.4,-6.5 z'),
             ('s', 'M8,9.7 v3 M6.5,11.2 h3'), ('s', dots((15.3, 12.3), (17.6, 10.2)))],
    'apps': [('s', rect(3.5, 3.5, 7, 7, 1.8)), ('s', rect(13.5, 3.5, 7, 7, 1.8)), ('s', rect(3.5, 13.5, 7, 7, 1.8)), ('s', rect(13.5, 13.5, 7, 7, 1.8))],
    'power': [('s', 'M12,3 v8.5'), ('s', 'M7,6.2 a8,8 0 1 0 10,0')],
    'folder': [('s', 'M3,7 a2,2 0 0 1 2,-2 h4.2 l2.3,2.5 h7.5 a2,2 0 0 1 2,2 v7.5 a2,2 0 0 1 -2,2 h-14 a2,2 0 0 1 -2,-2 z')],
    'air': [('s', rect(8, 3, 8, 18, 2.2)), ('s', 'M4.5,8 a8,8 0 0 0 0,8 M19.5,8 a8,8 0 0 1 0,8'), ('s', dots((12, 17.5)))],
    'mic': [('s', rect(9, 2.5, 6, 11.5, 3)), ('s', 'M5.5,11.5 a6.5,6.5 0 0 0 13,0 M12,18 v3.5')],
    'clipboard': [('s', rect(5, 4.5, 14, 17, 2)), ('s', rect(9, 2.5, 6, 4, 1)), ('s', 'M9,12 h6 M9,16 h4')],
    'lock': [('s', rect(5, 10.5, 14, 10.5, 2)), ('s', 'M8,10.5 V7.5 a4,4 0 0 1 8,0 v3')],
    'moon': [('s', 'M20.5,14.2 A8.7,8.7 0 1 1 9.8,3.5 a6.9,6.9 0 0 0 10.7,10.7 z')],
    'restart': [('s', 'M19.8,14.5 a8.2,8.2 0 1 1 -1.6,-7.7 l2.3,2.2'), ('s', 'M20.5,4 v5 h-5')],
    'screen_off': [('s', 'M6,3.5 h14 a2,2 0 0 1 2,2 v9.5 a2,2 0 0 1 -0.8,1.6 M15.5,17 H4 a2,2 0 0 1 -2,-2 V5.5 a2,2 0 0 1 0.6,-1.4'), ('s', 'M12,17 v3.5 M8,20.5 h8 M3,2.5 L21,20.5')],
    'bluetooth': [('s', 'M6.5,7 L17,17 L12,21.5 V2.5 L17,7 L6.5,17')],
    'wifi': [('s', 'M2,8.8 a15,15 0 0 1 20,0 M5.3,12.5 a10,10 0 0 1 13.4,0 M8.7,16.1 a5,5 0 0 1 6.6,0'), ('s', dots((12, 19.6)))],
    'usb': [('s', rect(7, 8.5, 10, 13, 2)), ('s', 'M9,8.5 V3 h6 v5.5'), ('s', dots((11, 5.6), (13, 5.6)))],
    'globe': [('s', circle(12, 12, 9.5)), ('s', 'M2.5,12 h19 M12,2.5 c5,5.5 5,13.5 0,19 M12,2.5 c-5,5.5 -5,13.5 0,19')],
    'send': [('s', 'M21.5,2.5 L10.5,13.5 M21.5,2.5 L14.5,21.5 L10.5,13.5 L2.5,9.5 Z')],
    'laptop': [('s', rect(4, 4, 16, 11.5, 2)), ('s', 'M2,19.5 h20')],
    'tv': [('s', rect(2, 6.5, 20, 13, 2)), ('s', 'M8,2.5 l4,4 l4,-4')],
    'volume_up': [('s', SPEAKER), ('s', 'M15.5,12 h6 M18.5,9 v6')],
    'volume_down': [('s', SPEAKER), ('s', 'M15.5,12 h6')],
    'volume_mute': [('s', SPEAKER), ('s', 'M16,9.5 l5,5 M21,9.5 l-5,5')],
    'play': [('f', 'M7.5,4.6 a1.2,1.2 0 0 1 1.8,-1 l11,7.4 a1.2,1.2 0 0 1 0,2 l-11,7.4 a1.2,1.2 0 0 1 -1.8,-1 z')],
    'play_pause': [('f', 'M3,5.6 a1,1 0 0 1 1.5,-0.9 l8.3,6.4 a1.1,1.1 0 0 1 0,1.8 l-8.3,6.4 a1,1 0 0 1 -1.5,-0.9 z'), ('s', 'M16.5,5.5 v13 M20.8,5.5 v13')],
    'next_track': [('f', 'M4,5.8 a1,1 0 0 1 1.6,-0.8 l8.6,6.2 a1,1 0 0 1 0,1.6 l-8.6,6.2 a1,1 0 0 1 -1.6,-0.8 z'), ('s', 'M19,5.5 v13')],
    'prev_track': [('f', 'M20,5.8 a1,1 0 0 0 -1.6,-0.8 l-8.6,6.2 a1,1 0 0 0 0,1.6 l8.6,6.2 a1,1 0 0 0 1.6,-0.8 z'), ('s', 'M5,5.5 v13')],
    'stop': [('f', rect(5.5, 5.5, 13, 13, 2.5))],
    'fullscreen': [('s', 'M3.5,8.5 v-5 h5 M15.5,3.5 h5 v5 M20.5,15.5 v5 h-5 M8.5,20.5 h-5 v-5')],
    'fullscreen_exit': [('s', 'M8.5,3.5 v5 h-5 M20.5,8.5 h-5 v-5 M15.5,20.5 v-5 h5 M3.5,15.5 h5 v5')],
    'bolt': [('s', 'M13.5,2.5 L4,13.8 h7 l-0.8,7.7 L20,10.2 h-7.2 z')],
    'timer': [('s', circle(12, 13.5, 8)), ('s', 'M12,9 v4.7 l3,1.8 M9.5,2.5 h5')],
    'download': [('s', 'M12,3 v12 M7,10.5 l5,5 l5,-5 M4,20.5 h16')],
    'windows': [('s', rect(7.5, 3, 13.5, 11, 1.8)), ('s', 'M16.5,17.5 v1.7 a1.8,1.8 0 0 1 -1.8,1.8 h-9.9 a1.8,1.8 0 0 1 -1.8,-1.8 v-7.4 a1.8,1.8 0 0 1 1.8,-1.8 h0')],
    'scroll': [('s', 'M7,8.5 l5,-5 l5,5 M7,15.5 l5,5 l5,-5')],
    'chevron': [('s', 'M9,5 l7,7 l-7,7')],
    'check': [('s', 'M4.5,12.5 l5,5 l10,-11')],
    'backspace': [('s', 'M8.5,5 h11 a2,2 0 0 1 2,2 v10 a2,2 0 0 1 -2,2 h-11 L2.5,12 z'), ('s', 'M12,9.5 l5,5 M17,9.5 l-5,5')],
    'enter': [('s', 'M20,5 v6 a3,3 0 0 1 -3,3 H4 M8.5,9.5 L4,14 l4.5,4.5')],
    'close': [('s', 'M5.5,5.5 l13,13 M18.5,5.5 l-13,13')],
    'add': [('s', 'M12,4.5 v15 M4.5,12 h15')],
    'copy': [('s', rect(8.5, 8.5, 12.5, 12.5, 2)), ('s', 'M15.5,8.5 V5 a2,2 0 0 0 -2,-2 H5 a2,2 0 0 0 -2,2 v8.5 a2,2 0 0 0 2,2 h3.5')],
    'link': [('s', 'M10,14 a4.5,4.5 0 0 0 6.6,0.3 l3.2,-3.2 a4.5,4.5 0 0 0 -6.4,-6.4 l-1.2,1.2 M14,10 a4.5,4.5 0 0 0 -6.6,-0.3 l-3.2,3.2 a4.5,4.5 0 0 0 6.4,6.4 l1.2,-1.2')],
    'calculator': [('s', rect(4.5, 2.5, 15, 19, 2)), ('s', 'M8.5,7 h7'), ('s', dots((8.5, 12), (12, 12), (15.5, 12), (8.5, 16.5), (12, 16.5), (15.5, 16.5)))],
    'note': [('s', 'M6,2.5 h8 l5,5 v12 a2,2 0 0 1 -2,2 h-11 a2,2 0 0 1 -2,-2 v-15 a2,2 0 0 1 2,-2 z M14,2.5 v5 h5'), ('s', 'M8,13 h7 M8,17 h5')],
    'sliders': [('s', circle(15, 7, 2.3)), ('s', circle(9, 17, 2.3)), ('s', 'M3.5,7 h9.2 M17.3,7 h3.2 M3.5,17 h3.2 M11.3,17 h9.2')],
    'activity': [('s', 'M2.5,12 h4 l3,-8 l5,16 l3,-8 h4')],
    'video': [('s', rect(2, 5, 20, 14, 4)), ('f', 'M10,9 L15.5,12 L10,15 Z')],
    'search': [('s', circle(10.5, 10.5, 7)), ('s', 'M15.7,15.7 L21,21')],
    'arrow_up': [('s', 'M12,20 V4.5 M5.5,11 L12,4.5 l6.5,6.5')],
    'arrow_down': [('s', 'M12,4 v15.5 M5.5,13 l6.5,6.5 l6.5,-6.5')],
    'arrow_left': [('s', 'M20,12 H4.5 M11,5.5 L4.5,12 l6.5,6.5')],
    'arrow_right': [('s', 'M4,12 h15.5 M13,5.5 l6.5,6.5 l-6.5,6.5')],
}

HEAD = '''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
'''


def main():
    folder = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'res', 'drawable')
    for name, parts in ICONS.items():
        text = HEAD
        for kind, path in parts:
            if kind == 's':
                text += ('    <path\n        android:pathData="%s"\n        android:strokeWidth="2"\n        android:strokeColor="#FF000000"\n'
                         '        android:strokeLineCap="round"\n        android:strokeLineJoin="round" />\n' % path)
            else:
                text += '    <path\n        android:fillColor="#FF000000"\n        android:pathData="%s" />\n' % path
        with open(os.path.join(folder, 'ic_%s.xml' % name), 'w', encoding='utf-8') as handle:
            handle.write(text + '</vector>\n')
    print('icons:', len(ICONS))


if __name__ == '__main__':
    main()
