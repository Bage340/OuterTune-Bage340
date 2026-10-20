# v92 B3 — итоговая приёмка конечного Range, 2026-10-20

**B3 DONE.** Это приёмка dirty candidate, не публикация релиза и не завершение B4/B6.
Рабочее дерево `codex/fix-scanner-library-l10n`, HEAD
`2662e90275ab906864cf4af544a622535e44afb2`; main исходниками не заменялся.
Телефон явно предоставлен владельцем19и20октября. VPN не переключался.

## Источник и установленный артефакт

- Release source manifest117: `1618e8d919c4d1b81a45e39f6261ae6b70471babd10d0f0b3085377c06a02540`.
- Preview APK: `afe11ebafedf53b1050e331092072e5796e3266a3d544d7d7edc183cd34abdb1`.
  Extracted installed hash повторно совпал при финальной проверке20октября.
- Сохранены Preview package, прежний signer, version0.11.1/code92; signature,
  16KiB alignment и minified guard strings проверены. Обновление без clear.
- Финальный manifest121: `43ac98168e8730c278cd831cd7aedf4b1abd97685852e9c30214239bdcfd440d`.
  Из исходных117файлов изменён только unit test (добавлен403case); остальные116
  byte-identical. Четыре новых файла — только androidTest; production release неизменен.

## Корневое исправление

`DownloadDataSource.kt` ограничивает только download DataSpec длиной закреплённого
представления, не расширяет маленькие cache holes и сохраняет original customData.
HTTP guard отвергает несовпадающие start/end/total Content-Range, короткий206,
неверную длину и ранний EOF, включая ответ без Content-Length. Неизвестная длина
не превращает произвольный частичный206 в целый файл. Игнорирующий Range200 и
resume проверены реальным loopback HTTP через две Media3 caches/OkHttp/CacheWriter.

`CachedStreamRepresentation.kt`, `DownloadUtil.kt`, `DownloadCachePolicy.kt`
сохраняют pinned total для загрузки и учитывают его при readiness/migration:
сокращённый index не объявляет неполное аудио готовым. Playback Range, auth,
качество, retry policy и допустимая параллельность не изменены этой правкой.

## Измерение скорости

Один и тот же own control, VISIONOS/itag251, HIGH, parallelism1, неизменный маршрут.
Каждый прогон действительно получил все3795507сетевых bytes, не cache hit:

| | Три полные загрузки, секунды | Медиана |
| --- | --- | --- |
| Baseline open-ended | 110.256 / 100.268 / 97.464 | 100.268 |
| Конечный Range0/3795507 | 1.145 / 1.410 / 1.582 | 1.410 |

Ускорение медианы **71.112×**. Baseline содержит один process-cold preparation,
candidate preparation-warm; отдельно время самого тела сократилось примерно
95–104s → 453/542/582ms, поэтому выигрыш не объясняется только preparation cache.
Это доказательство данного маршрута/формата, **не универсальная гарантия** скорости.
Отдельное уведомление о результате отправлено и принято владельцем.

## Проверки и фактические границы

| Проверка | Результат |
| --- | --- |
| Release JVM matrix | StableCore/PreviewCore/StableFull:506×3=1518PASS,81suite/variant,0fail/error/skip |
| Follow-up Range regression | 19×3=57PASS, включая реальный403 с сохранённым prefix и ограниченным retry |
| Core release lint / minified Preview | 0Error/Fatal;340/339Warnings+3Hints; buildSUCCESS9m49s |
| Точный текущий APK, force-stop после first_byte | Не COMPLETED до остановки; cold auto-resume442368+3353139=3795507, затем COMPLETED |
| Upgrade partial resume | Сохранённый prefix417792, остаток3377715, полный3795507 |
| Offline трёх own controls4/9/10 | Нет default network до cold launch; Play, middle/98%seek, EOS, errorNull; repeat/radios восстановлены |
| Parallelism1 | Mixed preflight, body peak1,3successful/2unavailable; background/restart/native cancel; ready сохранены |
| Parallelism2 | Mixed/active skip, resolution peak2,3successful; body peak1 в этом прогоне (не заявлены2одновременных тела) |
| Parallelism3 | Фактические body peak3 и resolution peak3; успешные файлы независимы от конечных unavailable ошибок |
| Потеря сети при активном теле | Default network:none, затем восстановлена; тело завершилось из буфера, corruption нет; реальный transport truncation здесь НЕ наблюдался |
| Live403 текущего release | IOS rejected URL invalidated; fresh VISIONOS/itag251 resolution1628ms, full3795507COMPLETED; loop отсутствует |
| Native Android storage | 6PASS: production migration/copy/publish/index, deleted/truncated span, interrupted/unavailable destination, Binder provider failure/recovery |
| Native WebView cipher | 2PASS: controlled hash/config rotation и один refresh при failed n с заменой окна |

Строгий дополнительный harness assertion, требующий именно усечения сетевого тела
после radio loss, не выполнился из-за буфера; сырой batch3 receipt не переписан в
PASS. Обязательная network-loss проверка выполнена; реальное сохранение незавершённого
тела отдельно доказано force-stop/resume текущего APK и HTTP truncation regressions.
Неудачные UI harness attempts не включены в PASS.

Storage проверялся на отдельных диагностических package и file-backed DocumentFile,
а отказ provider — через реальный Binder. Это **не массовая миграция личной библиотеки
и не испытание записи каждого vendor SAF provider**. Cipher использовал контролируемый
JS в настоящем Android WebView; неизвестные будущие YouTube players не гарантируются.
Offline доказан native player state/seek/EOS, не человеческим прослушиванием.
Диагностические packages удалены только после совпадения installed hashes.

## Сохранность и разрешённое восстановление очередей

Старое повреждение15октября затрагивало3из18Preview очередей. С отдельного согласия
владельца создан новый архив **из самого свежего native backup**, заменены только
queue/queue_song_map исходными18очередями/3101вхождением. Старый полный backup
поверх текущих данных не применялся. Guard дважды подтвердил отсутствие owner edits
между снимками; выполнено штатное Preview Restore.

Два post-export (один после force-stop/cold restart) и третий финальный export
подтвердили точные ID/метаданные/порядок/повторы/shuffle всех18очередей. Все остальные
таблицы, включая sqlite_sequence, и все свежие preferences сохранены. CRC/quick_check
OK, FK0. Библиотека2965songs/4playlists/1221members не потеряна; исходные3готовые
загрузки сохранены. Изменились только download dates собственных controls4/9/10;
active sentinel0, fixture9/11ready, остальные2конечно unavailable. Parallelism1,
airplane0/wifi1/mobile1, playback остановлен, VPN не переключался.

**Stable не обновлялась, не восстанавливалась и не очищалась.** Installed APK hash
неизменен. Два сегодняшних read-only native export совпали по каждой таблице и
preferences, CRC/quick_checkOK/FK0. Отличия от вчерашнего snapshot — прослушивания
до подключения и одна очередь796→6 — владелец прямо подтвердил как свои изменения;
они сохранены без отката к старому состоянию.

## Воспроизводимость / границы поставки

Приватные receipts, manifest, XML, backups и raw logs находятся вне Git в
`C:\Users\bage\.codex\tmp\outertune-range-20261019` и соседнем
`outertune-phone-20261019-return2`. Финальные aggregate receipts:
`final-b3-acceptance.json`, `final-preservation-result.json`.
В Git не добавлять backup/DB/токены/названия личных медиа/raw UI/logcat.

Review: проверены adversarial Range/EOF/cache/resume случаи, findings привели к
дополнительным RED→GREEN; финальная адресная сверка production deltas/source и
`git diff --check` выполнена. Aislop не поддерживает Kotlin/Java; score не заявлен.

Issue#16 должен оставаться OPEN до source integration/проверенной поставки B6;
старая needs-device-check для завершённой B3 больше не актуальна. Никаких
commit/push/публикации, изменения версии/тега/подписей. B4 WAITING_DEVICE/account
permission; B5/B6/F не запускались. Продолжение требует следующего запроса владельца.
