"""
Черновик приёма показаний из Android-приложения «Труд-1 Счётчики» (ru.trud1.smswater).

НЕ ПОДКЛЮЧЕНО к живому trud-1.ru. Это готовый модуль, который можно добавить
после отдельного решения, бэкапа и проверки.

Почему не включено сразу:
- nginx trud-1.ru отдаёт Django только /admin/ и /work/, а /api/* сейчас 404
  (статический корень). Нужна новая location в nginx.
- Показания на сайте проходят премодерацию (ControllerReadingSubmission) и
  проверку последовательности Reading.clean(). Писать SMS прямо в water_reading
  небезопасно для начислений.
- Поэтому endpoint только складывает SMS в отдельную таблицу-черновик
  (staging), а сотрудник потом переносит их штатной проверкой показаний.

Подключение (когда будет «го»):
1. Бэкап: ops/backup-trud-site.sh.
2. Скопировать файл в backend/water/sms_ingest.py.
3. Модель SmsWaterReading + миграция (makemigrations water).
4. config/urls.py: path('work/api/sms-water-readings', sms_ingest.ingest).
   Путь под /work/, потому что nginx уже проксирует /work/ в Django.
   Тогда адрес в приложении: https://trud-1.ru/work/api/sms-water-readings
5. В /etc/trud-1-site.env добавить TRUD_SMS_INGEST_TOKEN=<случайный ключ>;
   тот же ключ вписать в приложении: Настройки -> Ключ доступа.
6. manage.py migrate, перезапуск trud-1-site, smoke: главная 200, POST без
   токена -> 401, POST с токеном -> 200.

Запрос приложения:
POST, Authorization: Bearer <token>, Content-Type: application/json
{"source":"android-sms","readings":[{"client_id":1,"sender":"+7978...",
 "received_at":"2026-12-28T14:00:00+03:00","sms_timestamp_ms":1798462800000,
 "plot":"Лесная 24А","value":"345","cold":"","hot":"","parse_status":"ok",
 "edited":false,"raw_text":"..."}]}
Ответ 200: {"ok": true, "accepted": N, "duplicates": M}
"""
import hmac
import json
import os
from datetime import datetime
from decimal import Decimal, InvalidOperation

from django.db import models
from django.http import JsonResponse
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_POST


class SmsWaterReading(models.Model):
    """Черновик показания из SMS. Не влияет на water_reading до ручного переноса."""
    sender = models.CharField('Телефон отправителя', max_length=40, blank=True)
    sms_timestamp_ms = models.BigIntegerField('Время SMS, мс')
    received_at = models.DateTimeField('Время SMS', null=True, blank=True)
    raw_text = models.TextField('Текст SMS')
    plot = models.CharField('Участок из SMS', max_length=100, blank=True)
    value = models.DecimalField('Показание', max_digits=14, decimal_places=3, null=True, blank=True)
    cold = models.DecimalField('ХВС', max_digits=14, decimal_places=3, null=True, blank=True)
    hot = models.DecimalField('ГВС', max_digits=14, decimal_places=3, null=True, blank=True)
    parse_status = models.CharField('Распознавание', max_length=10, default='check')
    edited = models.BooleanField('Исправлено оператором', default=False)
    created_at = models.DateTimeField(auto_now_add=True)
    processed = models.BooleanField('Перенесено в показания', default=False)

    class Meta:
        app_label = 'water'
        verbose_name = 'Показание из SMS'
        verbose_name_plural = 'Показания из SMS'
        constraints = [models.UniqueConstraint(fields=['sender', 'sms_timestamp_ms', 'raw_text'], name='sms_reading_dedup')]


def _dec(v):
    if v in (None, ''):
        return None
    try:
        return Decimal(str(v).replace(',', '.'))
    except InvalidOperation:
        return None


@csrf_exempt
@require_POST
def ingest(request):
    expected = os.environ.get('TRUD_SMS_INGEST_TOKEN', '')
    auth = request.headers.get('Authorization', '')
    given = auth[7:] if auth.startswith('Bearer ') else ''
    if not expected or not hmac.compare_digest(given, expected):
        return JsonResponse({'ok': False, 'error': 'unauthorized'}, status=401)
    if len(request.body) > 2 * 1024 * 1024:
        return JsonResponse({'ok': False, 'error': 'too_large'}, status=413)
    try:
        data = json.loads(request.body.decode('utf-8'))
        items = data.get('readings', [])
        assert isinstance(items, list) and len(items) <= 2000
    except Exception:
        return JsonResponse({'ok': False, 'error': 'bad_json'}, status=400)
    accepted = duplicates = 0
    for it in items:
        if not isinstance(it, dict):
            continue
        try:
            ts = int(it.get('sms_timestamp_ms') or 0)
        except (TypeError, ValueError):
            continue
        received = None
        try:
            received = datetime.fromisoformat(str(it.get('received_at')))
        except ValueError:
            pass
        _, created = SmsWaterReading.objects.get_or_create(
            sender=str(it.get('sender', ''))[:40],
            sms_timestamp_ms=ts,
            raw_text=str(it.get('raw_text', ''))[:4000],
            defaults=dict(
                received_at=received,
                plot=str(it.get('plot', ''))[:100],
                value=_dec(it.get('value')),
                cold=_dec(it.get('cold')),
                hot=_dec(it.get('hot')),
                parse_status=str(it.get('parse_status', 'check'))[:10],
                edited=bool(it.get('edited')),
            ),
        )
        if created:
            accepted += 1
        else:
            duplicates += 1
    return JsonResponse({'ok': True, 'accepted': accepted, 'duplicates': duplicates})
