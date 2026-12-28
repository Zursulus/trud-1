#!/usr/bin/env python3
"""Личные уведомления Telegram для trud1-sms-api.

Строгий белый список: Ник (chat_id 1206552430, @zursulus) и Мося (@mimotik).
Всем остальным бот ничего не отвечает. Без TG_NOTIFY_BOT_TOKEN модуль спит.
Токен читается только из окружения и в логи не пишется.
"""
import json
import os
import queue
import sqlite3
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

MSK = ZoneInfo('Europe/Moscow')
LINES_PER_MESSAGE = 15
DISABLED_LOG = 'Telegram notifications disabled: TG_NOTIFY_BOT_TOKEN not set'

SCHEMA = '''
CREATE TABLE IF NOT EXISTS tg_allowed_chats (
    chat_id INTEGER PRIMARY KEY,
    username TEXT NOT NULL DEFAULT '',
    updated_at TEXT NOT NULL
);
'''

_db_path = None
_outbox = queue.Queue()
_started = False
_lock = threading.Lock()
_sender_hook = None  # tests may replace network send


def _now():
    return datetime.now(MSK).isoformat(timespec='seconds')


def token():
    return (os.environ.get('TG_NOTIFY_BOT_TOKEN') or '').strip()


def enabled():
    return bool(token())


def allowed_usernames():
    raw = os.environ.get('TG_ALLOWED_USERNAMES', 'zursulus,zursulus1,zursulus2,mimotik')
    names = {p.strip().lstrip('@').lower() for p in raw.split(',') if p.strip()}
    return names or {'zursulus', 'zursulus1', 'zursulus2', 'mimotik'}


def seed_chat_ids():
    raw = os.environ.get('TG_ALLOWED_CHAT_IDS', '1206552430')
    ids = set()
    for p in raw.split(','):
        p = p.strip()
        if p.lstrip('-').isdigit():
            ids.add(int(p))
    if not ids:
        ids.add(1206552430)
    return ids


def set_db(path):
    global _db_path
    _db_path = path


def _connect():
    c = sqlite3.connect(_db_path, timeout=15)
    c.row_factory = sqlite3.Row
    return c


def init_schema(path=None):
    if path:
        set_db(path)
    with _connect() as c:
        c.executescript(SCHEMA)
        for cid in seed_chat_ids():
            c.execute(
                'INSERT OR IGNORE INTO tg_allowed_chats (chat_id, username, updated_at) VALUES (?,?,?)',
                (cid, 'zursulus' if cid == 1206552430 else '', _now()),
            )


def stored_chat_ids():
    with _connect() as c:
        rows = c.execute('SELECT chat_id, username FROM tg_allowed_chats').fetchall()
    return rows


def registered_chat_ids():
    """Чаты, куда можно слать уведомления: посев + те, кто уже написал из белого списка."""
    ids = set(seed_chat_ids())
    names = allowed_usernames()
    for r in stored_chat_ids():
        uname = (r['username'] or '').lower()
        if int(r['chat_id']) in ids or uname in names or uname == '':
            # пустое имя допустимо только для заранее посеянного chat_id
            if int(r['chat_id']) in seed_chat_ids() or uname in names:
                ids.add(int(r['chat_id']))
    return ids


def is_allowed(chat_id, username):
    uname = (username or '').lstrip('@').lower()
    if uname and uname in allowed_usernames():
        return True
    try:
        cid = int(chat_id)
    except (TypeError, ValueError):
        return False
    if cid in seed_chat_ids():
        return True
    names = allowed_usernames()
    for r in stored_chat_ids():
        if int(r['chat_id']) == cid and (r['username'] or '').lower() in names:
            return True
    return False


def bind_chat(chat_id, username):
    uname = (username or '').lstrip('@').lower()
    with _connect() as c:
        c.execute(
            'INSERT INTO tg_allowed_chats (chat_id, username, updated_at) VALUES (?,?,?) '
            'ON CONFLICT(chat_id) DO UPDATE SET username=excluded.username, updated_at=excluded.updated_at',
            (int(chat_id), uname, _now()),
        )


def month_count():
    month = datetime.now(MSK).strftime('%Y-%m')
    with _connect() as c:
        try:
            n = c.execute('SELECT COUNT(*) FROM sms_water_test_readings WHERE month=?', (month,)).fetchone()[0]
        except sqlite3.Error:
            n = 0
    return n


def _plot(row):
    plot = (row.get('plot') or '').strip() or (row.get('plot_hint') or '').strip()
    return plot if plot else 'Без участка'


def _value(row):
    value = (row.get('value') or '').strip()
    if value:
        return value.replace('.', ',')
    parts = []
    cold = (row.get('cold') or '').strip()
    hot = (row.get('hot') or '').strip()
    if cold:
        parts.append('хол. ' + cold.replace('.', ','))
    if hot:
        parts.append('гор. ' + hot.replace('.', ','))
    return ', '.join(parts) if parts else '—'


def _badge(row):
    return '✅' if (row.get('parse_status') or '') == 'ok' else '⚠️ Проверить'


def reading_line(row):
    phone = (row.get('sender') or '').strip() or '—'
    return f"{_plot(row)} — Показание {_value(row)} — От: {phone} — {_badge(row)}"


def format_new_readings(rows):
    rows = list(rows)
    if not rows:
        return []
    lines = [reading_line(r) for r in rows]
    chunks = [lines[i:i + LINES_PER_MESSAGE] for i in range(0, len(lines), LINES_PER_MESSAGE)]
    messages = []
    total = len(rows)
    for i, chunk in enumerate(chunks):
        if len(chunks) == 1:
            head = f'Новых записей: {total}'
        else:
            head = f'Новых записей: {total} ({i + 1}/{len(chunks)})'
        messages.append(head + '\n' + '\n'.join(chunk))
    return messages


def format_edit(row):
    return 'Запись изменена\n' + reading_line(row)


def _log(msg):
    print(msg, file=sys.stderr, flush=True)


def _api(method, payload, timeout=35):
    tok = token()
    if not tok:
        return None
    url = 'https://api.telegram.org/bot' + tok + '/' + method
    data = urllib.parse.urlencode(payload).encode()
    req = urllib.request.Request(url, data=data, method='POST')
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode('utf-8'))
    except Exception as e:
        # URL содержит токен — в лог только тип ошибки.
        _log('Telegram ' + method + ' failed: ' + type(e).__name__)
        return None


def send_message(chat_id, text):
    if _sender_hook is not None:
        return _sender_hook(chat_id, text)
    if not enabled():
        return None
    return _api('sendMessage', {'chat_id': str(chat_id), 'text': text, 'disable_web_page_preview': 'true'})


def enqueue_texts(texts):
    if not texts or not enabled():
        return
    try:
        _outbox.put_nowait(list(texts))
    except Exception:
        pass


def notify_new(rows):
    try:
        enqueue_texts(format_new_readings(rows))
    except Exception as e:
        _log('Telegram notify_new skipped: ' + type(e).__name__)


def notify_edit(row):
    try:
        enqueue_texts([format_edit(row)])
    except Exception as e:
        _log('Telegram notify_edit skipped: ' + type(e).__name__)


def _deliver(texts):
    try:
        targets = registered_chat_ids()
    except Exception as e:
        _log('Telegram recipients unavailable: ' + type(e).__name__)
        return
    for text in texts:
        for cid in sorted(targets):
            try:
                send_message(cid, text)
            except Exception as e:
                _log('Telegram send skipped: ' + type(e).__name__)


def _sender_loop():
    while True:
        texts = _outbox.get()
        try:
            if enabled():
                _deliver(texts)
        except Exception as e:
            _log('Telegram sender error: ' + type(e).__name__)
        finally:
            _outbox.task_done()


def command_of(text):
    t = (text or '').strip()
    if not t.startswith('/'):
        return ''
    cmd = t.split()[0].split('@', 1)[0].lower()
    return cmd


def handle_update(update):
    """Вернуть список (chat_id, text) для ответа. Чужим — пустой список, без ответа."""
    msg = update.get('message') if isinstance(update, dict) else None
    if not isinstance(msg, dict):
        return []
    chat = msg.get('chat') or {}
    frm = msg.get('from') or {}
    if chat.get('type') and chat.get('type') != 'private':
        _log('Telegram ignored non-private chat id=%s' % chat.get('id'))
        return []
    chat_id = chat.get('id', frm.get('id'))
    username = frm.get('username') or ''
    if not is_allowed(chat_id, username):
        _log('Telegram rejected user id=%s username=%s' % (chat_id, username or '-'))
        return []
    try:
        bind_chat(chat_id, username)
    except Exception as e:
        _log('Telegram bind skipped: ' + type(e).__name__)
    cmd = command_of(msg.get('text') or '')
    if cmd == '/start':
        return [(int(chat_id), 'Готово, уведомления включены.')]
    if cmd == '/status':
        return [(int(chat_id), 'Записей за этот месяц: %d.' % month_count())]
    return []


def _poll_loop():
    offset = None
    while True:
        if not enabled():
            time.sleep(30)
            continue
        payload = {'timeout': 25, 'allowed_updates': json.dumps(['message'])}
        if offset is not None:
            payload['offset'] = offset
        data = _api('getUpdates', payload, timeout=40)
        if not data or not data.get('ok'):
            time.sleep(5)
            continue
        for upd in data.get('result') or []:
            try:
                offset = int(upd.get('update_id', 0)) + 1
            except (TypeError, ValueError):
                pass
            try:
                replies = handle_update(upd)
            except Exception as e:
                _log('Telegram update skipped: ' + type(e).__name__)
                replies = []
            for cid, text in replies:
                try:
                    send_message(cid, text)
                except Exception as e:
                    _log('Telegram reply skipped: ' + type(e).__name__)


def start_background(db_path):
    """Запустить отправитель и long-poll. Без токена — одна строка в лог и выход."""
    global _started
    set_db(db_path)
    init_schema(db_path)
    if not enabled():
        _log(DISABLED_LOG)
        return False
    with _lock:
        if _started:
            return True
        _started = True
    threading.Thread(target=_sender_loop, name='tg-sender', daemon=True).start()
    threading.Thread(target=_poll_loop, name='tg-poller', daemon=True).start()
    _log('Telegram notifications enabled')
    return True
