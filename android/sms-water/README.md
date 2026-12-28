# Труд-1 Счётчики — Android-приложение для сбора показаний воды из SMS

Пакет `ru.trud1.smswater` · версия 1.1 · minSdk 24 · targetSdk 34.

## Вкладки
- **На телефоне** — входящие SMS (новые и «Загрузить из входящих» за 7/30/90 дней), правка, «Отправить на сайт», «Экспорт CSV».
- **За месяц (сайт)** — выбор месяца ‹ ›, список из тестовой таблицы на trud-1.ru, итоги, правка и удаление прямо на сайте, «Выгрузить CSV за месяц».

В каждой карточке и в окне правки под адресом показан номер отправителя («От: …»). В обоих CSV есть колонка «Телефон».

Сервер: `https://trud-1.ru/work/api/sms-water-readings`. Ключ вшивается при сборке из `local.properties` (`trud1.apiKey=...`), этот файл в git не попадает.

Серверная часть: `server/`.

## Сборка
    export JAVA_HOME=/workspace/android-sdk/jdk/jdk-17.0.21.1+2
    export TRUD1_KS=/workspace/trud1-sms-apk/trud1-release.jks TRUD1_KS_PASS=...
    gradle :app:assembleRelease :app:testDebugUnitTest
