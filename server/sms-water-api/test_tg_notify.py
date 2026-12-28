#!/usr/bin/env python3
import os
import sqlite3
import tempfile
import unittest

import tg_notify


class TgNotifyTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = os.path.join(self.tmp.name, 't.sqlite3')
        c = sqlite3.connect(self.db)
        c.execute('''CREATE TABLE sms_water_test_readings (
            id INTEGER PRIMARY KEY, month TEXT, sender TEXT, plot TEXT, plot_hint TEXT,
            value TEXT, cold TEXT, hot TEXT, parse_status TEXT)''')
        c.commit()
        c.close()
        os.environ.pop('TG_NOTIFY_BOT_TOKEN', None)
        os.environ['TG_ALLOWED_USERNAMES'] = 'zursulus,mimotik'
        os.environ['TG_ALLOWED_CHAT_IDS'] = '1206552430'
        tg_notify._started = False
        tg_notify._sender_hook = None
        tg_notify.init_schema(self.db)
        self.sent = []
        tg_notify._sender_hook = lambda cid, text: self.sent.append((cid, text))

    def tearDown(self):
        tg_notify._sender_hook = None
        self.tmp.cleanup()

    def test_whitelist_allows_nick_and_mimotik(self):
        self.assertTrue(tg_notify.is_allowed(1206552430, 'zursulus'))
        self.assertTrue(tg_notify.is_allowed(1206552430, 'ZurSulus'))
        self.assertTrue(tg_notify.is_allowed(555001, 'Mimotik'))
        self.assertTrue(tg_notify.is_allowed(555001, '@MIMOTIK'))
        replies = tg_notify.handle_update({
            'message': {
                'chat': {'id': 555001, 'type': 'private'},
                'from': {'id': 555001, 'username': 'Mimotik'},
                'text': '/start',
            }
        })
        self.assertEqual(replies, [(555001, 'Готово, уведомления включены.')])
        self.assertIn(555001, tg_notify.registered_chat_ids())
        rows = {int(r['chat_id']): (r['username'] or '') for r in tg_notify.stored_chat_ids()}
        self.assertEqual(rows[1206552430], 'zursulus')
        self.assertEqual(rows[555001], 'mimotik')

    def test_unknown_user_silently_dropped(self):
        self.assertFalse(tg_notify.is_allowed(999999, 'stranger'))
        replies = tg_notify.handle_update({
            'message': {
                'chat': {'id': 999999, 'type': 'private'},
                'from': {'id': 999999, 'username': 'stranger'},
                'text': '/start',
            }
        })
        self.assertEqual(replies, [])
        replies2 = tg_notify.handle_update({
            'message': {
                'chat': {'id': 999999, 'type': 'private'},
                'from': {'id': 999999, 'username': 'stranger'},
                'text': '/status',
            }
        })
        self.assertEqual(replies2, [])
        self.assertEqual(self.sent, [])
        ids = {int(r['chat_id']) for r in tg_notify.stored_chat_ids()}
        self.assertNotIn(999999, ids)

    def test_batch_format_ok_and_check(self):
        rows = [
            {'plot': 'Дорожная 12', 'plot_hint': '', 'value': '249', 'cold': '', 'hot': '',
             'sender': '+79001112233', 'parse_status': 'ok'},
            {'plot': '', 'plot_hint': '', 'value': '241', 'cold': '', 'hot': '',
             'sender': '+79004445566', 'parse_status': 'check'},
        ]
        msgs = tg_notify.format_new_readings(rows)
        self.assertEqual(len(msgs), 1)
        text = msgs[0]
        self.assertIn('Новых записей: 2', text)
        self.assertIn('Дорожная 12', text)
        self.assertIn('Показание 249', text)
        self.assertIn('От: +79001112233', text)
        self.assertIn('✅', text)
        self.assertIn('Без участка', text)
        self.assertIn('От: +79004445566', text)
        self.assertIn('⚠️ Проверить', text)
        many = [dict(rows[0], value=str(i)) for i in range(16)]
        split = tg_notify.format_new_readings(many)
        self.assertEqual(len(split), 2)
        self.assertEqual(split[0].count('\n'), 15)  # header + 15 lines => 15 newlines
        edit = tg_notify.format_edit(rows[0])
        self.assertIn('Запись изменена', edit)
        self.assertIn('От: +79001112233', edit)

    def test_disabled_without_token(self):
        os.environ['TG_NOTIFY_BOT_TOKEN'] = ''
        self.assertFalse(tg_notify.enabled())
        started = tg_notify.start_background(self.db)
        self.assertFalse(started)
        tg_notify.notify_new([{'plot': '1', 'value': '2', 'sender': '3', 'parse_status': 'ok'}])
        self.assertTrue(tg_notify._outbox.empty())
        self.assertEqual(self.sent, [])


if __name__ == '__main__':
    unittest.main()
