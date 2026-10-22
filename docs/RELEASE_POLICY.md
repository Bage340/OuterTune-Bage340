# Процедура выпуска v92

Общая политика, version/package/certificate matrix и полномочия находятся в
[ENGINEERING](ENGINEERING.md), состояние и gate кандидата — в
[WORK_PLAN](WORK_PLAN.md). Этот файл — порядок действий, а не разрешение публиковать.
Запрос 2026-10-13 разрешает локальные технические проверки; выпуск ждёт B6 и приёмки.

1. Проверить актуальный запрос, обязательные bug gates текущего WORK_PLAN,
   phone pause и приёмку точного кандидата.
   Stable запись была отозвана по решению 2026-10-12; не восстанавливать её
   автоматически. Будущая публикация — Preview prerelease той же ревизии v92.
2. Зафиксировать exact source commit, приватный rollback APK/receipt, существующий
   релиз/tag/assets. Исторический тег не перемещать. Archive тега может отличаться
   от нового APK source: указать точный commit и команды source checkout в notes.
3. По [CUSTOM_BUILD](../CUSTOM_BUILD.md) выполнить source-bound checks и собрать
   `stableCoreRelease` + `previewCoreRelease` из одного источника. Не выдавать
   неподписанный APK или промежуточный старый CI artifact за проверенную пару.
4. Проверить actual applicationId, versionName/code, единственную ожидаемую
   подпись каждого APK, 16 KiB alignment, SHA-256 и minification. Подписи сверить
   с ENGINEERING; приватные properties/keys не попадают в Git/artifacts/logs.
5. Пройти обязательные device checks с точным источником/пакетом и свежим обычным
   Stable backup в Preview, сохранив независимый Preview backup. Телефон должен
   быть явно доступен; обновление не требует uninstall/data clear. При отказе
   same-code update остановиться с сохранёнными данными и фактической ошибкой.
6. Подготовить notes: изменения, source commit, два APK filename/package/hash,
   что проверено и какие ограничения остались. Исправления и PAUSED/SKIP не
   объявлять готовыми. Шаблон — [RELEASE_NOTES_v92](RELEASE_NOTES_v92.md).
   По запросу21октября обязательно разделить «Проверено / стабильно в указанном
   охвате» и «Нестабильно / не проверено / известные ограничения». Привязать
   утверждения к package/source и реальным tests; TODO не выдавать за готовое.
7. Сначала заново прочитать release inventory и exact target по тегу. Если нужный
   Preview prerelease существует, обновлять только его в рамках актуального
   разрешения. Если отсутствует, не подменять исторический v91 и не воссоздавать
   отозванную Stable запись: создание нового Preview ждёт B6 и относящегося
   разрешения. Проверка21октября нашла только v91; это snapshot, не вечный факт.
   Публичная пара состоит ровно из
   ровно `OuterTune-Bage340-0.11.1-v92-stable-core.apk` и
   `OuterTune-Bage340-0.11.1-v92-preview.apk`. Full source-buildable, третьим
   публичным APK в этом режиме не является. Во время замены не утверждать,
   что pair готов, пока оба remote assets и их digest не проверены.
8. Проверить remote filenames/digests/source/notes/prerelease flag; сохранить
   receipt, обновить WORK_PLAN и Issues по их критериям. При сбое оставить
   честный статус и безопасный rollback, без уничтожения новых данных.

Обычный package с Stable cert внутри Preview-релиза предназначен для существующей
библиотеки пользователя. Preview package с Preview cert — для изолированных
тестов. Разница подписей не заменяет разницу packages. На GitHub это один Preview
релиз, не принятая Stable promotion. Новая Stable promotion и следующий v93
требуют отдельных прямых решений владельца.

Исторические release records, commits, tags и changelogs не удалять/не переписывать
без отдельного прямого разрешения. Уже разрешённый отзыв Stable от 2026-10-12
не разрешает очистку других релизов или истории.
