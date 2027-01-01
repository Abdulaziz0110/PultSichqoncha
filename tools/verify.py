#!/usr/bin/env python3
"""Static checks before delivery: resource keys, format arguments, imports, opt-ins and forbidden patterns."""
import os, re, sys, xml.etree.ElementTree as ET

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
errors, warns = [], []


def err(m): errors.append(m)


def kt_files():
    for base in ['app/src', 'core/engine/src']:
        for d, _, fs in os.walk(os.path.join(ROOT, base)):
            for f in fs:
                if f.endswith('.kt') or f.endswith('.kts') or f.endswith('.xml'):
                    yield os.path.join(d, f)
    for f in ['build.gradle.kts', 'settings.gradle.kts']:
        yield os.path.join(ROOT, f)


# ------------------------------------------------------------------ invisible chars / BOM
for p in kt_files():
    raw = open(p, 'rb').read()
    if raw.startswith(b'\xef\xbb\xbf'): err('BOM: ' + p)
    t = raw.decode('utf-8')
    for ch in [' ', '﻿', '​', '‌', '‍', '⁠']:
        if ch in t: err('invisible char %r in %s' % (ch, p))

# ------------------------------------------------------------------ resources
res = ET.parse(os.path.join(ROOT, 'app/src/main/res/values/strings.xml')).getroot()
strings = {e.get('name'): (e.text or '') for e in res if e.tag == 'string'}
arrays = {e.get('name') for e in res if e.tag == 'string-array'}


def placeholders(s):
    return sorted(set((int(a), t) for a, t in re.findall(r'%(\d+)\$(?:\.\d+)?([sdf])', s)))


main_kt = []
for d, _, fs in os.walk(os.path.join(ROOT, 'app/src/main/java')):
    for f in fs:
        if f.endswith('.kt'): main_kt.append(os.path.join(d, f))

used = set()
for p in main_kt:
    t = open(p, encoding='utf-8').read()
    for kind, key in re.findall(r'R\.(string|array)\.([a-zA-Z0-9_]+)', t):
        used.add((kind, key))
        if kind == 'string' and key not in strings: err('missing string %s (%s)' % (key, p))
        if kind == 'array' and key not in arrays: err('missing array %s (%s)' % (key, p))
for k in strings:
    if ('string', k) not in used and k != 'app_name': warns.append('unused string ' + k)


def split_args(s):
    """split a call argument list at top-level commas"""
    out, depth, cur, q = [], 0, '', None
    i = 0
    while i < len(s):
        c = s[i]
        if q:
            cur += c
            if c == '\\': cur += s[i + 1]; i += 1
            elif c == q: q = None
        elif c in '"\'':
            q = c; cur += c
        elif c in '([{':
            depth += 1; cur += c
        elif c in ')]}':
            depth -= 1; cur += c
        elif c == ',' and depth == 0:
            out.append(cur.strip()); cur = ''
        else:
            cur += c
        i += 1
    if cur.strip(): out.append(cur.strip())
    return out


def call_body(t, start):
    """t[start] == '(' ; returns content until matching ')'"""
    depth, i, q = 0, start, None
    while i < len(t):
        c = t[i]
        if q:
            if c == '\\': i += 1
            elif c == q: q = None
        elif c == '"': q = c
        elif c == '(': depth += 1
        elif c == ')':
            depth -= 1
            if depth == 0: return t[start + 1:i]
        i += 1
    return ''


INT_HINTS = re.compile(r'(\.size|count|Count|Number|\bn\b|stars|roundNo|rounds|index|total|correct|need|players|Penalty|Percent|percent|decisions|mistakes|quiz|points|Points|facts\[|\btotals\[|\bpos\b|\bk\b|maxLead|samples|tablePoints|rate|\.lo\b|\.hi\b|number|\bi\b|\bf\.|toInt\(\)|Cards\.count)')
for p in main_kt:
    t = open(p, encoding='utf-8').read()
    for m in re.finditer(r'stringResource\(', t):
        body = call_body(t, m.end() - 1)
        args = split_args(body)
        if not args: continue
        keym = re.match(r'R\.string\.(\w+)$', args[0])
        if not keym:
            # conditional ids: check every id has no placeholders when called without args
            ids = re.findall(r'R\.string\.(\w+)', args[0])
            for k in ids:
                if k in strings and placeholders(strings[k]) and len(args) == 1:
                    err('%s: %s needs arguments' % (os.path.basename(p), k))
            continue
        key = keym.group(1)
        if key not in strings: continue
        ph = placeholders(strings[key])
        n = len(args) - 1
        if len(ph) != n:
            err('%s: %s expects %d args, got %d' % (os.path.basename(p), key, len(ph), n))
            continue
        for (idx, typ) in ph:
            a = args[idx]
            looks_string = 'Text(' in a or a.startswith('"') or 'labels.' in a or 'fmt1(' in a or 'stringResource' in a or 'moveText' in a or 'Line' in a or 'toString()' in a or 'who' == a or 'line' == a or a.startswith('s.id') or 'stepId' in a
            if typ == 'd' and looks_string:
                err('%s: %s arg %d is %%d but looks like a String: %s' % (os.path.basename(p), key, idx, a))
            if typ == 'f' and (looks_string or not re.search(r'(sensitivity|Speed|Sensitivity|scroll)', a)):
                err('%s: %s arg %d is %%f but looks wrong: %s' % (os.path.basename(p), key, idx, a))
            if typ == 's' and not looks_string and INT_HINTS.search(a):
                err('%s: %s arg %d is %%s but looks like a number: %s' % (os.path.basename(p), key, idx, a))

# ------------------------------------------------------------------ imports of project symbols
decl = {}
for d, _, fs in os.walk(ROOT):
    if '/build/' in d or '/.gradle' in d: continue
    for f in fs:
        if not f.endswith('.kt'): continue
        p = os.path.join(d, f)
        t = open(p, encoding='utf-8').read()
        pkg = re.search(r'^package ([\w.]+)', t, re.M)
        if not pkg: continue
        for m in re.finditer(r'^(?:@\w+\s+)*(?:(?:private|internal|public|data|sealed|enum|abstract|open|inline|const)\s+)*(?:class|object|interface|fun|val|var)\s+(?:<[^>]+>\s*)?(?:[\w.]+\.)?(\w+)', t, re.M):
            decl.setdefault(pkg.group(1), set()).add(m.group(1))
for d, _, fs in os.walk(ROOT):
    for f in fs:
        if not f.endswith('.kt'): continue
        p = os.path.join(d, f)
        t = open(p, encoding='utf-8').read()
        for imp in re.findall(r'^import (uz\.pult\.[\w.]+)', t, re.M):
            pkg, name = imp.rsplit('.', 1)
            if pkg in decl and name in decl[pkg]: continue
            if pkg == 'uz.pult.sichqoncha' and name == 'R': continue
            err('unresolved import %s in %s' % (imp, f))

# ------------------------------------------------------------------ well known symbols must be imported
KNOWN = {
    'Modifier': 'androidx.compose.ui.Modifier', 'Alignment': 'androidx.compose.ui.Alignment',
    'Arrangement': 'androidx.compose.foundation.layout.Arrangement', 'Text': 'androidx.compose.material3.Text',
    'Row': 'androidx.compose.foundation.layout.Row', 'Column': 'androidx.compose.foundation.layout.Column',
    'Box': 'androidx.compose.foundation.layout.Box', 'Spacer': 'androidx.compose.foundation.layout.Spacer',
    'Button': 'androidx.compose.material3.Button', 'OutlinedButton': 'androidx.compose.material3.OutlinedButton',
    'TextButton': 'androidx.compose.material3.TextButton', 'Icon': 'androidx.compose.material3.Icon',
    'Card': 'androidx.compose.material3.Card', 'CardDefaults': 'androidx.compose.material3.CardDefaults',
    'MaterialTheme': 'androidx.compose.material3.MaterialTheme', 'Scaffold': 'androidx.compose.material3.Scaffold',
    'LinearProgressIndicator': 'androidx.compose.material3.LinearProgressIndicator',
    'CircularProgressIndicator': 'androidx.compose.material3.CircularProgressIndicator',
    'Switch': 'androidx.compose.material3.Switch', 'TopAppBar': 'androidx.compose.material3.TopAppBar',
    'TopAppBarDefaults': 'androidx.compose.material3.TopAppBarDefaults', 'IconButton': 'androidx.compose.material3.IconButton',
    'LazyColumn': 'androidx.compose.foundation.lazy.LazyColumn', 'FlowRow': 'androidx.compose.foundation.layout.FlowRow',
    'Icons': 'androidx.compose.material.icons.Icons', 'Color': 'androidx.compose.ui.graphics.Color',
    'FontWeight': 'androidx.compose.ui.text.font.FontWeight', 'RoundedCornerShape': 'androidx.compose.foundation.shape.RoundedCornerShape',
    'PaddingValues': 'androidx.compose.foundation.layout.PaddingValues', 'BoxWithConstraints': 'androidx.compose.foundation.layout.BoxWithConstraints',
    'Composable': 'androidx.compose.runtime.Composable', 'LaunchedEffect': 'androidx.compose.runtime.LaunchedEffect',
    'Random': 'java.util.Random', 'Locale': 'java.util.Locale', 'Job': 'kotlinx.coroutines.Job', 'Deferred': 'kotlinx.coroutines.Deferred',
    'Dispatchers': 'kotlinx.coroutines.Dispatchers', 'MutableStateFlow': 'kotlinx.coroutines.flow.MutableStateFlow',
    'StateFlow': 'kotlinx.coroutines.flow.StateFlow', 'Flow': 'kotlinx.coroutines.flow.Flow', 'ViewModel': 'androidx.lifecycle.ViewModel',
}
FUNCS = {
    'remember': 'androidx.compose.runtime.remember', 'mutableStateOf': 'androidx.compose.runtime.mutableStateOf',
    'mutableLongStateOf': 'androidx.compose.runtime.mutableLongStateOf', 'stringResource': 'androidx.compose.ui.res.stringResource',
    'stringArrayResource': 'androidx.compose.ui.res.stringArrayResource', 'rememberScrollState': 'androidx.compose.foundation.rememberScrollState',
    'verticalScroll': 'androidx.compose.foundation.verticalScroll', 'padding': 'androidx.compose.foundation.layout.padding',
    'fillMaxWidth': 'androidx.compose.foundation.layout.fillMaxWidth', 'fillMaxSize': 'androidx.compose.foundation.layout.fillMaxSize',
    'height': 'androidx.compose.foundation.layout.height', 'width': 'androidx.compose.foundation.layout.width',
    'size': 'androidx.compose.foundation.layout.size', 'heightIn': 'androidx.compose.foundation.layout.heightIn',
    'aspectRatio': 'androidx.compose.foundation.layout.aspectRatio', 'offset': 'androidx.compose.foundation.layout.offset',
    'background': 'androidx.compose.foundation.background', 'border': 'androidx.compose.foundation.border',
    'clickable': 'androidx.compose.foundation.clickable', 'clip': 'androidx.compose.ui.draw.clip', 'alpha': 'androidx.compose.ui.draw.alpha',
    'collectAsStateWithLifecycle': 'androidx.lifecycle.compose.collectAsStateWithLifecycle',
    'rememberCoroutineScope': 'androidx.compose.runtime.rememberCoroutineScope', 'launch': 'kotlinx.coroutines.launch',
    'async': 'kotlinx.coroutines.async', 'delay': 'kotlinx.coroutines.delay', 'withContext': 'kotlinx.coroutines.withContext',
    'joinAll': 'kotlinx.coroutines.joinAll', 'asStateFlow': 'kotlinx.coroutines.flow.asStateFlow', 'update': 'kotlinx.coroutines.flow.update',
    'items': 'androidx.compose.foundation.lazy.items', 'viewModel': 'androidx.lifecycle.viewmodel.compose.viewModel',
    'viewModelFactory': 'androidx.lifecycle.viewmodel.viewModelFactory', 'initializer': 'androidx.lifecycle.viewmodel.initializer',
    'darkColorScheme': 'androidx.compose.material3.darkColorScheme', 'map': None,
}
PROPS = {'dp': 'androidx.compose.ui.unit.dp', 'sp': 'androidx.compose.ui.unit.sp', 'getValue': None}
for p in main_kt:
    t = open(p, encoding='utf-8').read()
    imports = set(re.findall(r'^import ([\w.]+)', t, re.M))
    pkg = re.search(r'^package ([\w.]+)', t, re.M).group(1)
    body = re.sub(r'^import .*$', '', t, flags=re.M)
    body_nostr = re.sub(r'"(?:\\.|[^"\\])*"', '""', body)
    body_nostr = re.sub(r'//.*', '', body_nostr)
    body_nostr = re.sub(r'/\*.*?\*/', '', body_nostr, flags=re.S)
    for name, full in KNOWN.items():
        if re.search(r'(?<![\w.])' + name + r'\b', body_nostr) and full not in imports:
            if name in decl.get(pkg, set()): continue
            if re.search(r'class\s+' + name + r'\b', body_nostr): continue
            err('%s: uses %s without import %s' % (os.path.basename(p), name, full))
    for name, full in FUNCS.items():
        if full is None: continue
        if re.search(r'(?<![\w])\.?' + name + r'\s*[({]', body_nostr) and full not in imports:
            # method calls like scope.launch also need the import (extension), list.map does not
            if name in ('items',) and 'LazyColumn' not in body_nostr: continue
            if name == 'update' and '.update {' not in body_nostr: continue
            if name == 'launch' and not re.search(r'(?<![Ll]auncher)\.launch\s*[({]|(?<![\w.])launch\s*[({]', body_nostr): continue
            if name in ('padding', 'height', 'width', 'size', 'offset', 'background', 'border', 'clickable', 'clip', 'alpha', 'aspectRatio', 'heightIn', 'fillMaxWidth', 'fillMaxSize', 'verticalScroll') and not re.search(r'\.' + name + r'\(', body_nostr):
                continue
            if name in ('padding', 'height', 'width', 'size') and not re.search(r'(Modifier|\))\s*\.\s*' + name + r'\(|\n\s*\.' + name + r'\(', body_nostr):
                continue
            err('%s: calls %s without import %s' % (os.path.basename(p), name, full))
    for name, full in PROPS.items():
        if full and re.search(r'\d\.' + name + r'\b|\)\.' + name + r'\b|\w\.' + name + r'\b', body_nostr) and full not in imports:
            err('%s: uses .%s without import %s' % (os.path.basename(p), name, full))
    if re.search(r'\bby\s+(remember|\w+\.collectAsState|vm\.)', body_nostr) or ' by ' in body_nostr and 'collectAsStateWithLifecycle' in body_nostr:
        if 'androidx.compose.runtime.getValue' not in imports: err('%s: delegate without getValue import' % os.path.basename(p))
    if re.search(r'\bvar\s+\w+\s+by\s+remember', body_nostr) and 'androidx.compose.runtime.setValue' not in imports:
        err('%s: var delegate without setValue import' % os.path.basename(p))
    # icons
    for icon in re.findall(r'Icons\.(?:AutoMirrored\.)?Filled\.(\w+)', body_nostr):
        auto = 'Icons.AutoMirrored.Filled.' + icon in body_nostr
        full = ('androidx.compose.material.icons.automirrored.filled.' if auto else 'androidx.compose.material.icons.filled.') + icon
        if full not in imports: err('%s: icon %s not imported (%s)' % (os.path.basename(p), icon, full))
    # opt-ins
    for sym, ann in [('FlowRow', 'ExperimentalLayoutApi'), ('TopAppBar(', 'ExperimentalMaterial3Api'), ('DatePicker', 'ExperimentalMaterial3Api'),
                     ('combinedClickable', 'ExperimentalFoundationApi'), ('debounce', 'FlowPreview')]:
        if sym in body_nostr and ('@OptIn(' + ann) not in body_nostr:
            err('%s: %s needs @OptIn(%s)' % (os.path.basename(p), sym, ann))

# ------------------------------------------------------------------ forbidden patterns
for p in list(main_kt) + [os.path.join(d, f) for d, _, fs in os.walk(os.path.join(ROOT, 'core/engine/src')) for f in fs if f.endswith('.kt')]:
    t = open(p, encoding='utf-8').read()
    nostr = re.sub(r'"(?:\\.|[^"\\])*"', '""', t)
    nostr = re.sub(r'//.*', '', nostr)
    name = os.path.basename(p)
    if '!!' in nostr: err(name + ': !! used')
    for bad in ['runBlocking', 'fallbackToDestructiveMigration', '.reversed()', '.removeFirst()', '.removeLast()', 'GlobalScope']:
        if bad in nostr: err('%s: forbidden %s' % (name, bad))
    # mutableStateOf outside remember
    for line in nostr.split('\n'):
        if re.search(r'mutable\w*StateOf\(', line) and 'remember' not in line and 'MutableStateFlow' not in line:
            err('%s: mutableStateOf outside remember: %s' % (name, line.strip()))
    # composable reads inside onClick / launch lambdas
    for m in re.finditer(r'(onClick\s*=\s*\{|onClick\s*=\s*\(\{|\.launch\s*\{|onCheckedChange\s*=\s*\{|onValue\s*=?\s*\{)', nostr):
        start = nostr.index('{', m.start())
        depth, i = 0, start
        while i < len(nostr):
            if nostr[i] == '{': depth += 1
            elif nostr[i] == '}':
                depth -= 1
                if depth == 0: break
            i += 1
        lam = nostr[start:i]
        # nested composable content lambdas of Buttons are after the onClick lambda, so lam is only the handler
        for bad in ['stringResource(', 'MaterialTheme.', 'LocalContext.current', 'LocalConfiguration.current']:
            if bad in lam: err('%s: %s inside handler lambda' % (name, bad))
    # LazyListScope: direct composable reads between LazyColumn { and item {
    for m in re.finditer(r'LazyColumn\(', nostr):
        body = call_body(nostr, m.end() - 1)
        after = nostr[m.end() - 1 + len(body) + 2:]
        if not after.lstrip().startswith('{'): continue
        st = nostr.index('{', m.end() - 1 + len(body) + 1)
        depth, i = 0, st
        while i < len(nostr):
            if nostr[i] == '{': depth += 1
            elif nostr[i] == '}':
                depth -= 1
                if depth == 0: break
            i += 1
        scope = nostr[st + 1:i]
        # remove item/items bodies
        flat, depth2, j, skipping = '', 0, 0, 0
        k = 0
        out = ''
        while k < len(scope):
            mm = re.match(r'(item|items)\s*\(', scope[k:])
            if mm and depth2 == 0:
                # skip call args and the following lambda body
                b = call_body(scope, k + mm.end() - 1)
                k = k + mm.end() + len(b) + 1
                rest = scope[k:]
                ws = len(rest) - len(rest.lstrip())
                k += ws
                if k < len(scope) and scope[k] == '{':
                    d3 = 0
                    while k < len(scope):
                        if scope[k] == '{': d3 += 1
                        elif scope[k] == '}':
                            d3 -= 1
                            if d3 == 0: k += 1; break
                        k += 1
                continue
            out += scope[k]
            k += 1
        for bad in ['stringResource(', 'MaterialTheme.', '.current']:
            if bad in out: err('%s: %s directly in LazyListScope: %s' % (name, bad, out[max(0,out.index(bad)-200):out.index(bad)+50]))
    # duplicate literal keys in lazy lists
    keys = re.findall(r'item\(key\s*=\s*"([^"]+)"', t)
    if len(keys) != len(set(keys)): err(name + ': duplicate lazy item keys')
    # composable calls inside try
    if re.search(r'try\s*\{[^}]*@Composable', nostr): err(name + ': composable inside try')

for w in warns: print('WARN', w)
for e in errors: print('ERROR', e)
print('verify: %d errors, %d warnings' % (len(errors), len(warns)))
sys.exit(1 if errors else 0)
