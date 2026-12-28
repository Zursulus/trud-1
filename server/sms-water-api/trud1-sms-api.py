#!/usr/bin/env python3
"""Тестовый приём показаний воды из SMS (приложение «Труд-1 Счётчики»).

Отдельный маленький сервис на 127.0.0.1, своя SQLite-база с единственной
таблицей sms_water_test_readings. Боевые таблицы trud_site не изменяются:
из Postgres читаются только телефоны и участки для подсказки (read-only).
nginx передаёт сюда /work/api/sms-water-readings.
"""
import csv
import hmac
import io
import json
import os
import re
import sqlite3
import subprocess
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
from zoneinfo import ZoneInfo

import tg_notify

MSK = ZoneInfo('Europe/Moscow')
DB = os.environ.get('TRUD_SMS_DB', '/var/lib/trud1-sms-api/sms_water_test.sqlite3')
TOKEN = os.environ.get('TRUD_SMS_API_KEY', '')
PREFIX = '/work/api/sms-water-readings'
BUCKET_MS = 15 * 60 * 1000
MAX_BODY = 2 * 1024 * 1024

SCHEMA = '''
CREATE TABLE IF NOT EXISTS sms_water_test_readings (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    month TEXT NOT NULL,
    sms_time INTEGER NOT NULL,
    sms_bucket INTEGER NOT NULL,
    sender TEXT NOT NULL DEFAULT '',
    sender_key TEXT NOT NULL DEFAULT '',
    plot TEXT NOT NULL DEFAULT '',
    plot_hint TEXT NOT NULL DEFAULT '',
    value TEXT NOT NULL DEFAULT '',
    cold TEXT NOT NULL DEFAULT '',
    hot TEXT NOT NULL DEFAULT '',
    parse_status TEXT NOT NULL DEFAULT 'check',
    raw_text TEXT NOT NULL DEFAULT '',
    note TEXT NOT NULL DEFAULT '',
    edited INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    UNIQUE(sender_key, sms_bucket, raw_text)
);
CREATE INDEX IF NOT EXISTS sms_water_test_month ON sms_water_test_readings(month);
'''


def db():
    c = sqlite3.connect(DB, timeout=15)
    c.row_factory = sqlite3.Row
    return c


def init():
    os.makedirs(os.path.dirname(DB), exist_ok=True)
    with db() as c:
        c.executescript(SCHEMA)


def now_iso():
    return datetime.now(MSK).isoformat(timespec='seconds')


def phone_key(p):
    d = re.sub(r'\D', '', p or '')
    return d[-10:] if len(d) >= 10 else d


def ms_to_msk(ms):
    return datetime.fromtimestamp(ms / 1000, tz=timezone.utc).astimezone(MSK)


def parse_time(item):
    v = item.get('sms_timestamp_ms')
    if v not in (None, ''):
        try:
            return int(v)
        except (TypeError, ValueError):
            pass
    s = item.get('received_at') or item.get('sms_time')
    if s:
        try:
            dt = datetime.fromisoformat(str(s).replace('Z', '+00:00'))
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=MSK)
            return int(dt.timestamp() * 1000)
        except ValueError:
            pass
    return int(datetime.now(timezone.utc).timestamp() * 1000)


def clean(v, n=200):
    if v is None:
        return ''
    return str(v).strip()[:n]


def num(v):
    return clean(v, 30).replace(',', '.')


# ---- read-only подсказка участка по телефону из боевого реестра ----
_hint_cache = {'at': 0, 'map': {}}


def plot_hints():
    import time
    if time.time() - _hint_cache['at'] < 300:
        return _hint_cache['map']
    m = {}
    try:
        sql = ("SELECT phone, plot FROM water_account WHERE phone <> '' AND archived = false "
               "UNION ALL "
               "SELECT p.phone, a.plot FROM water_person p "
               "JOIN water_plotrelation r ON r.person_id = p.id "
               "JOIN water_landplot lp ON lp.id = r.plot_id "
               "JOIN water_account a ON a.id = lp.account_id "
               "WHERE p.phone <> ''")
        out = subprocess.run(
            ['runuser', '-u', 'postgres', '--', 'psql', '-d', 'trud_site', '-At', '-F', '\t', '-c',
             'SET default_transaction_read_only = on; ' + sql],
            capture_output=True, text=True, timeout=10,
            env={**os.environ, 'PGOPTIONS': '-c default_transaction_read_only=on'},
        )
        tmp = {}
        for line in out.stdout.splitlines():
            if '\t' not in line:
                continue
            ph, plot = line.split('\t', 1)
            k = phone_key(ph)
            if len(k) == 10 and plot.strip():
                tmp.setdefault(k, set()).add(plot.strip())
        m = {k: next(iter(v)) for k, v in tmp.items() if len(v) == 1}
    except Exception:
        m = {}
    _hint_cache['at'] = time.time()
    _hint_cache['map'] = m
    return m


def row_json(r):
    return {
        'id': r['id'], 'month': r['month'], 'sms_time': r['sms_time'],
        'sms_time_msk': ms_to_msk(r['sms_time']).isoformat(timespec='seconds'),
        'sender': r['sender'], 'plot': r['plot'], 'plot_hint': r['plot_hint'],
        'value': r['value'], 'cold': r['cold'], 'hot': r['hot'],
        'parse_status': r['parse_status'], 'raw_text': r['raw_text'],
        'note': r['note'], 'edited': bool(r['edited']),
        'created_at': r['created_at'], 'updated_at': r['updated_at'],
    }


def months_list(c):
    return [r[0] for r in c.execute('SELECT DISTINCT month FROM sms_water_test_readings ORDER BY month DESC')]


class H(BaseHTTPRequestHandler):
    server_version = 'trud1-sms-api'
    sys_version = ''

    def log_message(self, fmt, *args):
        pass

    def send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def authorized(self):
        if not TOKEN:
            return False
        key = self.headers.get('X-Api-Key', '')
        auth = self.headers.get('Authorization', '')
        if not key and auth.startswith('Bearer '):
            key = auth[7:].strip()
        return bool(key) and hmac.compare_digest(key.encode(), TOKEN.encode())

    def body_json(self):
        n = int(self.headers.get('Content-Length') or 0)
        if n > MAX_BODY:
            raise ValueError('too_large')
        raw = self.rfile.read(n) if n else b''
        return json.loads(raw.decode('utf-8') or '{}')

    def route(self):
        u = urlparse(self.path)
        path = u.path.rstrip('/') if u.path != PREFIX + '/' else PREFIX
        if not path.startswith(PREFIX):
            return None, None, parse_qs(u.query)
        rest = path[len(PREFIX):].strip('/')
        return rest, u.path, parse_qs(u.query)

    def guard(self):
        rest, _, q = self.route()
        if rest is None:
            self.send_json(404, {'ok': False, 'error': 'not_found'})
            return None
        if not self.authorized():
            self.send_json(401, {'ok': False, 'error': 'unauthorized'})
            return None
        return rest, q

    # ---------- GET ----------
    def do_GET(self):
        g = self.guard()
        if g is None:
            return
        rest, q = g
        month = (q.get('month') or [datetime.now(MSK).strftime('%Y-%m')])[0]
        if not re.fullmatch(r'\d{4}-\d{2}', month):
            return self.send_json(400, {'ok': False, 'error': 'bad_month'})
        with db() as c:
            rows = c.execute('SELECT * FROM sms_water_test_readings WHERE month=? ORDER BY sms_time DESC, id DESC', (month,)).fetchall()
            if rest == 'export.csv':
                return self.csv(month, rows)
            if rest != '':
                return self.send_json(404, {'ok': False, 'error': 'not_found'})
            ok = sum(1 for r in rows if r['parse_status'] == 'ok')
            return self.send_json(200, {
                'ok': True, 'month': month, 'months': months_list(c),
                'summary': {'total': len(rows), 'ok': ok, 'needs_check': len(rows) - ok},
                'readings': [row_json(r) for r in rows],
            })

    def csv(self, month, rows):
        buf = io.StringIO()
        w = csv.writer(buf, delimiter=';', quoting=csv.QUOTE_ALL, lineterminator='\r\n')
        w.writerow(['№', 'Дата SMS', 'Телефон', 'Участок', 'Подсказка по телефону', 'Показание', 'ХВС', 'ГВС', 'Распознавание', 'Примечание', 'Текст SMS'])
        for r in sorted(rows, key=lambda r: (r['sms_time'], r['id'])):
            w.writerow([
                r['id'], ms_to_msk(r['sms_time']).strftime('%d.%m.%Y %H:%M'), r['sender'], r['plot'], r['plot_hint'],
                r['value'].replace('.', ','), r['cold'].replace('.', ','), r['hot'].replace('.', ','),
                'Распознано' if r['parse_status'] == 'ok' else 'Проверить', r['note'], r['raw_text'].replace('\n', ' '),
            ])
        body = ('\ufeff' + buf.getvalue()).encode('utf-8')
        self.send_response(200)
        self.send_header('Content-Type', 'text/csv; charset=utf-8')
        self.send_header('Content-Disposition', f'attachment; filename="trud1-sms-{month}.csv"')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    # ---------- POST ----------
    def do_POST(self):
        g = self.guard()
        if g is None:
            return
        rest, _ = g
        m = re.fullmatch(r'(\d+)/(update|delete)', rest)
        if m:
            return self.update(int(m.group(1))) if m.group(2) == 'update' else self.delete(int(m.group(1)))
        if rest != '':
            return self.send_json(404, {'ok': False, 'error': 'not_found'})
        try:
            data = self.body_json()
        except Exception:
            return self.send_json(400, {'ok': False, 'error': 'bad_json'})
        if isinstance(data, list):
            items = data
        elif isinstance(data, dict) and isinstance(data.get('readings'), list):
            items = data['readings']
        elif isinstance(data, dict):
            items = [data]
        else:
            return self.send_json(400, {'ok': False, 'error': 'bad_json'})
        if len(items) > 2000:
            return self.send_json(413, {'ok': False, 'error': 'too_many'})
        hints = plot_hints()
        accepted, duplicates, ids = 0, 0, []
        fresh = []
        with db() as c:
            for it in items:
                if not isinstance(it, dict):
                    continue
                sender = clean(it.get('sender'), 40)
                skey = phone_key(sender) or sender
                raw = clean(it.get('raw_text'), 4000)
                ts = parse_time(it)
                bucket = ts // BUCKET_MS
                month = ms_to_msk(ts).strftime('%Y-%m')
                plot = clean(it.get('plot'), 100)
                hint = hints.get(skey, '') if len(skey) == 10 else ''
                status = clean(it.get('parse_status'), 10) or 'check'
                if status not in ('ok', 'check'):
                    status = 'check'
                note = clean(it.get('note'), 500)
                # Если в SMS нет улицы, а телефон однозначно найден в реестре — подставляем участок из реестра.
                if hint and (not plot or not re.search(r'[А-Яа-яA-Za-z]', plot)):
                    if not plot or hint.split()[-1].upper().startswith(plot.upper()):
                        plot = hint
                        if plot and num(it.get('value')):
                            status = 'ok'
                        note = (note + '; ' if note else '') + 'Участок подставлен по телефону'
                # Дубль: тот же отправитель и текст в соседних 15-минутных интервалах.
                dup = c.execute(
                    'SELECT id FROM sms_water_test_readings WHERE sender_key=? AND raw_text=? AND sms_bucket BETWEEN ? AND ?',
                    (skey, raw, bucket - 1, bucket + 1)).fetchone()
                if dup:
                    duplicates += 1
                    ids.append(dup['id'])
                    continue
                t = now_iso()
                cur = c.execute(
                    'INSERT OR IGNORE INTO sms_water_test_readings (month, sms_time, sms_bucket, sender, sender_key, plot, plot_hint, value, cold, hot, parse_status, raw_text, note, edited, created_at, updated_at) '
                    'VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
                    (month, ts, bucket, sender, skey, plot, hint, num(it.get('value')), num(it.get('cold')), num(it.get('hot')),
                     status, raw, note, 1 if it.get('edited') else 0, t, t))
                if cur.rowcount:
                    accepted += 1
                    ids.append(cur.lastrowid)
                    saved = c.execute('SELECT * FROM sms_water_test_readings WHERE id=?', (cur.lastrowid,)).fetchone()
                    if saved:
                        fresh.append(dict(saved))
                else:
                    duplicates += 1
        if fresh:
            tg_notify.notify_new(fresh)
        return self.send_json(200, {'ok': True, 'accepted': accepted, 'duplicates': duplicates, 'ids': ids})

    # ---------- PATCH / update ----------
    def do_PATCH(self):
        g = self.guard()
        if g is None:
            return
        rest, _ = g
        if not re.fullmatch(r'\d+', rest):
            return self.send_json(404, {'ok': False, 'error': 'not_found'})
        return self.update(int(rest))

    def do_PUT(self):
        return self.do_PATCH()

    def update(self, rid):
        try:
            data = self.body_json()
            assert isinstance(data, dict)
        except Exception:
            return self.send_json(400, {'ok': False, 'error': 'bad_json'})
        fields = {}
        for k in ('plot', 'note'):
            if k in data:
                fields[k] = clean(data[k], 500 if k == 'note' else 100)
        for k in ('value', 'cold', 'hot'):
            if k in data:
                fields[k] = num(data[k])
        if 'parse_status' in data:
            st = clean(data['parse_status'], 10)
            if st in ('ok', 'check'):
                fields['parse_status'] = st
        with db() as c:
            r = c.execute('SELECT * FROM sms_water_test_readings WHERE id=?', (rid,)).fetchone()
            if not r:
                return self.send_json(404, {'ok': False, 'error': 'not_found'})
            if fields:
                fields['edited'] = 1
                fields['updated_at'] = now_iso()
                c.execute('UPDATE sms_water_test_readings SET ' + ', '.join(f'{k}=?' for k in fields) + ' WHERE id=?',
                          list(fields.values()) + [rid])
            r = c.execute('SELECT * FROM sms_water_test_readings WHERE id=?', (rid,)).fetchone()
        if fields:
            tg_notify.notify_edit(dict(r))
        return self.send_json(200, {'ok': True, 'reading': row_json(r)})

    # ---------- DELETE ----------
    def do_DELETE(self):
        g = self.guard()
        if g is None:
            return
        rest, _ = g
        if not re.fullmatch(r'\d+', rest):
            return self.send_json(404, {'ok': False, 'error': 'not_found'})
        return self.delete(int(rest))

    def delete(self, rid):
        with db() as c:
            cur = c.execute('DELETE FROM sms_water_test_readings WHERE id=?', (rid,))
        if not cur.rowcount:
            return self.send_json(404, {'ok': False, 'error': 'not_found'})
        return self.send_json(200, {'ok': True, 'deleted': rid})


if __name__ == '__main__':
    init()
    tg_notify.start_background(DB)
    port = int(os.environ.get('TRUD_SMS_PORT', '18091'))
    ThreadingHTTPServer(('127.0.0.1', port), H).serve_forever()
