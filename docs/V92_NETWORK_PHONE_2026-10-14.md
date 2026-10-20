# NETWORK v92: частичная приёмка 2026-10-14

Телефон вновь PAUSED по прямому запросу владельца. После этого запроса ADB,
установка, чтение и изменение телефона не выполняются. B3 не завершён;
актуальная очередь и ограничения — в [WORK_PLAN](WORK_PLAN.md).

## Исходники и установленный кандидат

- Ветка `codex/fix-scanner-library-l10n`, HEAD
  `2662e90275ab906864cf4af544a622535e44afb2` плюс сохранённые dirty sources.
- Последний non-Markdown source manifest:
  `c133ad3e5a80704951c0633e2be9fcce874cfe0f8f799ceb65cc5bc76c1389a8`.
- Preview Core universal APK SHA-256:
  `1c2a1ba96b8883b2af2d29d17619a2d727d38ec14e8ece5f422f389248a81a32`.
- Package `com.dd3boh.outertune.preview`, версия `0.11.1`/code92;
  прежний sole signer
  `25f64fa07f67e341a5847286f7111d59f92d189255d0cf37b1283375f340bf63`.
  Release assembly, apksigner, 16KiB zipalign и update без очистки данных — PASS.
  Stable APK в этой приёмке не обновлялся. Коммита, push, новой пары и публикации нет.

## Ротация player.js и диагностика

Device warning подтвердил неизвестный player `21090930`. Bundled regression
через production parser сначала получил null, затем прошёл после добавления
точной записи `RG(5,5449,INPUT)`/`xa`/STS20738 из
[ZemerTeam/zemer-cipher936415767057b5ad74ad1591a2c4fea2c55d9321](https://github.com/ZemerTeam/zemer-cipher/blob/936415767057b5ad74ad1591a2c4fea2c55d9321/library/src/main/assets/player_configs.json).
GPL-3.0 attribution и старые entries сохранены. Runtime загрузка конфигураций
не вводилась. Диагностика содержит публичный8hex player hash.

Release R8 удалял Log.d transport counters. Эти существующие счётчики переведены
на Log.i; callback DownloadManager теперь сообщает только state/paused/requirements,
bytes/contentLength/stopReason и класс ошибки. Названия, ID, URL, credentials и
exception messages в новые сообщения не добавлены. Progress ограничен интервалом
5 секунд; transfer closed не означает завершённую загрузку.

Два независимых targeted review: блокирующих замечаний нет. Mapping test доказывает
наличие правильной записи, но не изолирует причину исторического HTTP403:
во время приёмки также менялась сеть по действию владельца.

## Сохранность данных

Native Preview и Stable backup созданы до восстановления; ZIP CRC, SQLite
quick_check и foreign-key check прошли. Fresh Stable backup восстановлен только
в Preview. Сверка включает song.db-wal: все таблицы совпали по row hash кроме
song.dateDownload.511 отметок сброшены, поскольку backup не содержит аудио;
другие поля song, плейлисты, occurrences и очередь совпали.

Исходная Preview-копия и прежние установленные APK сохранены для восстановления.
Приватные ZIP/DB/WAL, полные логи, XML и receipts находятся вне Git в
`C:\Users\bage\.codex\tmp\outertune-phone-20261014`.
Fresh повторная сверка Stable после всех phone tests не выполнена до новой паузы.

## Зафиксированные результаты

| Проверка | Свидетельство | Граница вывода |
| --- | --- | --- |
| Полный контрольный файл1 | DownloadManager COMPLETED; bytes=contentLength=3433755; network body3433755bytes/13416ms,255944bytes/s; request→first byte856ms | Целый файл больше1MiB на точном кандидате; closed отдельно не использовался как completion |
| Полный контрольный файл2 | COMPLETED; bytes=contentLength=4605080; network body4605080bytes/801ms,5749163bytes/s; request→first byte609ms | Второй отдельный полный файл; сеть/cache/качество не были парным baseline |
| Недоступные library tracks | Конечный UNPLAYABLE/REQUEST_ERROR,0bytes; один измеренный отказ около11s | Не бесконечный прогресс; недоступность конкретного элемента не доказывает общий сбой загрузок |
| Отмена повторной загрузки файла2 | Body closed122880bytes; STOPPED с stopReason1, committed bytes114688/4605080 | Незавершённое не стало COMPLETED; final partial cache мог дописать последний chunk до остановки |
| Перезапуск и ручной повтор файла2 | Последний snapshot: DOWNLOADING,122880/4605080bytes,stopReason0 | Сохранённая часть использована; итоговый COMPLETED не снят до паузы |
| Offline файл1 | Нет default network до холодного запуска; playback state3, position29874ms; после seek state3,position124443ms | Декодирование и seek без сети подтверждены runtime |
| Seek к концу файла1 | После перехода к последним секундам при отсутствии сети позиция вернулась к15395ms,state3; UI duration3:33 | Совместимо с повтором очереди; отдельный EOS/stopped callback и слышимость не зафиксированы |
| Настройки сети | Перед паузой flags airplane_mode_on/wifi_on/mobile_data восстановлены к исходным значениям | VPN configuration не переключалась исполнителем; новое состояние после паузы не читается |

Две скорости выше — наблюдения HTTP body, а не median/tail, универсальная скорость
или доказанный выигрыш относительно старого APK. Полные файлы и cancellation
привязаны к текущему release source; реальное число metadata/validation HTTP calls
не измерено. Некоторые незавершённые операции подготовки и медленные ранние попытки
не имеют terminal snapshot, поэтому не отмечены успешными.

## Что требуется после явного возобновления телефона

Локальный финал точного source: Stable Core439 tests, Preview Core439 tests,
Full download/cipher selection61 tests — всего939 PASS,0failures/errors/skips.
Оба Core release lint PASS с0errors; прежние340/338warnings+3hints. Все89source
file hashes и APK hash повторно совпали. Aislop Kotlin не поддерживает;
выполнены native compiler/tests/lint и ручной review, CLI score не заявлен.

1. Снять итог текущего ручного resume и проверить полный файл2 офлайн; отдельно
   зафиксировать EOS и сохранность первого завершённого файла после отказа/отмены.
2. Завершить P0-12 и P1-04..06: mixed batch10–20jobs, concurrency1/2/3,
   completed/active/new/unavailable, корректные counts и отсутствие дублей.
3. P1-07..09 и P2-05/06: missing test file, network loss, bounded retry, batch cancel,
   background/return/process stop. Только изолированная Preview и тестовые файлы.
4. Сопоставимые cold/warm повторения с одинаковыми route/quality/cache; CDN403/rotation
   и proxy/VPN acceptance. Fresh Stable native export и сравнение данных/очереди.

До полного gate B3 не получает DONE; B4–B6/F1–F3 и публикация не начинаются.
