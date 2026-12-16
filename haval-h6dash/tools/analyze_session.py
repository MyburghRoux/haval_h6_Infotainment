#!/usr/bin/env python3
"""Summarise a car session made by tools/car.sh (or any folder of logcat text files).

    python3 tools/analyze_session.py ../car-logs/session-YYYYMMDD-HHMM

Reads every logcat*.txt / live-*.txt / *snapshot-all*.txt in the folder, drive/*.csv,
and popup-*/ captures. Prints a report and writes report.md next to them.
"""
import csv, glob, os, re, statistics, sys
from collections import Counter, defaultdict

LINE = re.compile(r'^(\d\d-\d\d) (\d\d:\d\d:\d\d\.\d+)\s+(\d+)\s+(\d+)\s+([VDIWEF])\s+(.*?)\s*: (.*)$')
PROPS = {0x11600301: 'coolant', 0x11600304: 'oil temp', 0x11600308: 'range', 0x15600501: 'cabin temp',
         0x11600207: 'speed', 0x11600208: 'display speed'}


def read_logs(d):
    files = sorted(set(glob.glob(os.path.join(d, 'logcat*.txt')) + glob.glob(os.path.join(d, 'live-*.txt'))
                       + glob.glob(os.path.join(d, '*snapshot-all*.txt'))))
    seen, out = set(), []
    for f in files:
        for raw in open(f, encoding='utf-8', errors='replace'):
            m = LINE.match(raw.rstrip('\n'))
            if not m or raw in seen:
                continue
            seen.add(raw)
            out.append(m.groups())
    out.sort(key=lambda g: (g[0], g[1]))
    return files, out


def app_pids(lines):
    pids = set()
    for _, _, pid, _, _, tag, msg in lines:
        if tag == 'H6Dash':
            pids.add(pid)
        m = re.search(r'Start proc (\d+):com\.haval\.h6dash', msg)
        if m:
            pids.add(m.group(1))
    return pids


def section(title, rows):
    return ['', '## ' + title, ''] + (rows or ['(nothing)'])


def main(d):
    rep = ['# Car session report', '', 'Folder: ' + d]
    files, lines = read_logs(d)
    rep.append('Log files: %d, distinct lines: %d%s' % (len(files), len(lines),
               (', %s %s to %s %s' % (lines[0][0], lines[0][1][:8], lines[-1][0], lines[-1][1][:8])) if lines else ''))
    pids = app_pids(lines)

    # 1. health
    rows = []
    crash = [l for l in lines if l[5] == 'AndroidRuntime' and ('h6dash' in l[6] or l[2] in pids)]
    anr = [l for l in lines if 'ANR in com.haval.h6dash' in l[6]]
    rows.append('- H6 Dash processes seen: %s' % (', '.join(sorted(pids)) or 'none'))
    rows.append('- Crash lines: %d, ANRs: %d' % (len(crash), len(anr)))
    for l in crash[:8]:
        rows.append('    %s %s %s' % (l[1][:8], l[5], l[6][:160]))
    warn = Counter(l[6][:90] for l in lines if l[2] in pids and l[4] in 'WEF' and 'avc: denied' not in l[6])
    for msg, n in warn.most_common(8):
        rows.append('- %dx warning from the app: %s' % (n, msg))
    for l in lines:
        if l[5] == 'H6Dash' and not l[6].startswith('control:'):
            rows.append('    %s %s' % (l[1][:8], l[6][:150]))
    rep += section('H6 Dash health', rows[:40])

    # 2. log volume
    rows = []
    if lines:
        mine = sum(1 for l in lines if l[2] in pids)
        span = max(1, secs(lines[-1][1]) - secs(lines[0][1]))
        rows.append('- %d of %d lines (%.0f%%) came from H6 Dash, %.1f a second (first drive: 28%%, about 50 a second)'
                    % (mine, len(lines), 100.0 * mine / len(lines), mine / span))
        top = Counter(l[5] for l in lines if l[2] in pids).most_common(5)
        rows.append('- by tag: ' + ', '.join('%s %d' % t for t in top))
    miss = Counter()
    for l in lines:
        m = re.search(r'not in config list:0x([0-9a-f]+)', l[6])
        if m:
            miss[int(m.group(1), 16)] += 1
    for pid_, n in miss.most_common():
        rows.append('- %d x "not in config" for 0x%x (%s)' % (n, pid_, PROPS.get(pid_, '?')))
    rep += section('Log volume', rows)

    # 3. controls
    rows = []
    res = defaultdict(list)
    for l in lines:
        if l[5] != 'H6Dash' or not l[6].startswith('control: '):
            continue
        msg = l[6][9:]
        m = re.match(r'(.*?) (confirmed by the car|sent, car did not confirm.*)$', msg)
        if m:
            res[m.group(1)].append('confirmed' if m.group(2).startswith('confirmed') else 'NOT confirmed')
        elif ' not sent: ' in msg:
            what, why = msg.split(' not sent: ', 1)
            res[what].append('not sent (%s)' % why)
        elif msg.startswith('refused'):
            res[msg].append('refused')
        elif msg.startswith('controls turned'):
            rows.append('- %s %s' % (l[1][:8], msg))
    for what, outs in res.items():
        c = Counter(outs)
        rows.append('- %-40s %s' % (what, ', '.join('%s x%d' % kv for kv in c.items())))
    rep += section('Controls (sent -> did the car take it?)', rows)

    # 4. drive log
    rows = []
    csvs = sorted(glob.glob(os.path.join(d, 'drive', '*.csv')))
    data = []
    for f in csvs:
        with open(f, encoding='utf-8', errors='replace') as fh:
            data += list(csv.DictReader(fh))
    if data:
        rows.append('- %d seconds in %d file(s), %s to %s' % (len(data), len(csvs), data[0]['time'], data[-1]['time']))
        pairs = [(fl(r['speed_kmh']), fl(r['gps_kmh']), fl(r['speed_raw']), fl(r['speed_display_raw'])) for r in data]
        moving = [p for p in pairs if p[1] is not None and p[1] >= 10 and p[0] is not None]
        if moving:
            ratio = statistics.median(p[0] / p[1] for p in moving)
            rows.append('- car speed / GPS speed above 10 km/h: median %.3f over %d s (1.00 = the scale is right; '
                        'the cluster usually reads a few %% high)' % (ratio, len(moving)))
            disp = [p for p in moving if p[3] is not None and p[3] > 0]
            if disp:
                rows.append('- display-speed property / GPS: median %.3f over %d s' % (statistics.median(p[3] / p[1] for p in disp), len(disp)))
            else:
                rows.append('- display-speed property: no value while moving')
            rows.append('- top speed: car %.0f km/h, GPS %.0f km/h' % (max(p[0] for p in moving), max(p[1] for p in moving)))
        else:
            rows.append('- never above 10 km/h with GPS, so speed can\'t be checked')
        for col in ('speed_unit', 'torque_state', 'drive_mode_state'):
            c = Counter(r.get(col, '') or '(normal)' for r in data)
            rows.append('- %s: %s' % (col, ', '.join('%s %d s' % kv for kv in c.most_common(4))))
        tq = [fl(r['torque_front']) for r in data if fl(r['torque_front']) is not None]
        rows.append('- torque split had a value for %d of %d s%s' % (len(tq), len(data),
                    (' (front %.0f to %.0f)' % (min(tq), max(tq))) if tq else ''))
        dm = Counter(r['drive_mode'] for r in data)
        rows.append('- drive mode values: ' + ', '.join('%s %d s' % kv for kv in dm.most_common(5)))
        if 'pitch' in data[0]:
            still = [r for r in data if fl(r['speed_kmh']) is not None and fl(r['speed_kmh']) < 1 and fl(r['pitch']) is not None]
            if still:
                pp = [fl(r['pitch']) for r in still]; rr = [fl(r['roll']) for r in still]
                rows.append('- tilt while stopped (%d s): pitch median %.1f (%.1f to %.1f), roll median %.1f (%.1f to %.1f)'
                            % (len(still), statistics.median(pp), min(pp), max(pp), statistics.median(rr), min(rr), max(rr)))
                g = [(fl(r['grav_x']), fl(r['grav_y']), fl(r['grav_z'])) for r in still if fl(r['grav_x']) is not None]
                if g:
                    rows.append('- gravity as the sensor reports it while stopped (x/y/z, m/s2): median %.2f / %.2f / %.2f'
                                % tuple(statistics.median(v[i] for v in g) for i in range(3)))
            notes = Counter(r.get('tilt', '') for r in data)
            rows.append('- tilt setup: ' + ', '.join('%s %d s' % kv for kv in notes.most_common(3)))
    elif csvs:
        rows.append('- %d drive log file(s) but no lines in them (H6 Dash writes once it has car data)' % len(csvs))
    else:
        rows.append('- no drive/*.csv in this folder (tools/car.sh pull copies them)')
    rep += section('Drive log', rows)

    # 5. AC pop-up
    rows = []
    for p in sorted(glob.glob(os.path.join(d, 'popup-*'))):
        before = wins(os.path.join(p, 'windows-before.txt'))
        after = set()
        for f in glob.glob(os.path.join(p, 'windows-[0-9]*.txt')):
            after |= wins(f)
        new = sorted(after - before)
        nf = os.path.join(p, 'note.txt')
        note = (' [' + open(nf).read().strip() + ']') if os.path.exists(nf) else ''
        rows.append('- %s%s: %d window(s) appeared: %s' % (os.path.basename(p), note, len(new), '; '.join(new) or 'none'))
    popup_log = [l for l in lines if re.search(r'(?i)hvac.*(show|popup|window|dialog)|(show|popup|dialog).*hvac', l[6])
                 and l[2] not in pids]
    for l in popup_log[:12]:
        rows.append('    %s %s %s' % (l[1][:8], l[5], l[6][:150]))
    rep += section('AC pop-up', rows)

    # 6. pulled apps
    rows = ['- %s (%d KB)' % (os.path.basename(f), os.path.getsize(f) // 1024)
            for f in sorted(glob.glob(os.path.join(d, 'apks', '*.apk')))]
    rep += section('Car apps copied for research', rows)

    text = '\n'.join(rep) + '\n'
    print(text)
    try:
        with open(os.path.join(d, 'report.md'), 'w') as fh:
            fh.write(text)
    except OSError:
        pass


def wins(f):
    if not os.path.exists(f):
        return set()
    return set(re.sub(r'Window\{[0-9a-f]+ u0 |\}', '', w) for w in re.findall(r'Window\{[0-9a-f]+ u0 [^}]+\}', open(f, errors='replace').read()))


def fl(v):
    try:
        return float(v)
    except (TypeError, ValueError):
        return None


def secs(t):
    h, m, s = t.split(':')
    return int(h) * 3600 + int(m) * 60 + float(s)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '.')
