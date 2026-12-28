# Тестовый приём показаний из SMS на trud-1.ru

Отдельный сервис `trud1-sms-api.service` (Python, 127.0.0.1:18091) со своей SQLite-базой
`/var/lib/trud1-sms-api/sms_water_test.sqlite3`, таблица `sms_water_test_readings`.
Боевые таблицы trud_site не меняются; из Postgres только читаются телефоны и участки для подсказки.

nginx: в `/etc/nginx/sites-available/trud-1` добавлен блок
`location ^~ /work/api/sms-water-readings { proxy_pass http://127.0.0.1:18091; include /etc/nginx/snippets/trud-proxy.conf; }`.

Ключ доступа лежит в `/etc/trud1-sms-api.env` (права 600) и в `local.properties` сборки Android (`trud1.apiKey`). В git не хранится.

Запросы: заголовок `X-Api-Key: <ключ>` или `Authorization: Bearer <ключ>`.
- POST `/work/api/sms-water-readings` — одна запись или `{readings:[...]}`; дубли по отправителю + тексту в пределах ~15 минут.
- GET `/work/api/sms-water-readings?month=YYYY-MM` — список за месяц, месяцы, итоги.
- PATCH `/work/api/sms-water-readings/<id>` или POST `/work/api/sms-water-readings/<id>/update` — правка plot, value, cold, hot, parse_status, note.
- DELETE `/work/api/sms-water-readings/<id>` или POST `/work/api/sms-water-readings/<id>/delete`.
- GET `/work/api/sms-water-readings/export.csv?month=YYYY-MM` — CSV UTF-8 BOM, разделитель `;`, колонка «Телефон».
