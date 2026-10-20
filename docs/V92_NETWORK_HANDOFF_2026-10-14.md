# OuterTune-Bage340: продолжение NETWORK v92 после 2026-10-14

Это снимок завершённой локальной работы и частичных device tests, подготовленный
по просьбе владельца перед исчерпанием5hлимита. В новом запуске сверить состояние
с реальным workspace. Главные документы: полностью
[ENGINEERING](ENGINEERING.md), [WORK_PLAN](WORK_PLAN.md), применимые AGENTS/overrides.
Подробности device evidence — [ledger](V92_NETWORK_PHONE_2026-10-14.md).

## Текущий режим

- Телефон PAUSED новым прямым сообщением владельца от2026-10-14. Запрещены любые
  ADB/device действия, включая чтение, backup, install, logcat и настройки.
  Обычное «продолжай» не снимает паузу; нужна явная доступность телефона.
- B1 DONE; B2 DONE; B3 WAITING_DEVICE. B4–B6 и F1–F3 не начинались.
- VersionName0.11.1, versionCode92, ревизияv92. Исторический tag0.11.1-v92
  остаётся на f067bd08434b1c76d1725857e1436fe4a0d6a93c.
- Режим будущей поставки: один Preview prerelease с двумя Core APK — прежний
  Stable package/signature и отдельный Preview package/signature. Full должен
  собираться из исходников. Stable release отозван; его восстановление требует
  нового прямого запроса. Новая публикация ждёт gate и разрешения.
- Нет новых commit/push/publication. Dirty worktree сохранён; не reset/clean,
  не очищать пользовательские данные, не менять подписи и не коммитить приватное.

## Где находится текущий кандидат

| Объект | Значение |
| --- | --- |
| Technical worktree | C:\Users\bage\.codex\worktrees\scanner-library-l10n\OuterTune |
| Branch/HEAD | codex/fix-scanner-library-l10n /2662e90275ab906864cf4af544a622535e44afb2 плюс dirty sources |
| Primary checkout | C:\Users\bage\Documents\ChatGPT\OuterTune на main; сюда синхронизирована документация, не технические изменения |
| Latest non-MD manifest | c133ad3e5a80704951c0633e2be9fcce874cfe0f8f799ceb65cc5bc76c1389a8;89files |
| Latest installed Preview APK SHA256 | 1c2a1ba96b8883b2af2d29d17619a2d727d38ec14e8ece5f422f389248a81a32 |
| APK path | app/build/outputs/apk/previewCore/release/OuterTune-0.11.1-preview-core-universal-release-92.apk в technical worktree |
| Preview package/cert | com.dd3boh.outertune.preview /25f64fa07f67e341a5847286f7111d59f92d189255d0cf37b1283375f340bf63 |
| Stable package/cert | com.dd3boh.outertune /98de410a5f16c5743ca3885d4ded7850fab73730a99bfd67f5912a5d91f6b736; установленный Stable APK в этой приёмке не обновлялся |

Сборка последнего Preview, sole signer, package/version,16KiB alignment и update
без очистки данных были проверены. Эти сведения не гарантируют, что владелец
не изменил установленное приложение после паузы; при возобновлении сверить receipt.

## Что уже реализовано и проверено

### B1: не повторять неоднозначные business mutations

Отдельный production mutationClient;13business write endpoints. Redirect/retry
для mutations выключены в Ktor/OkHttp; final request body one-shot. Socket tests
проверяют одновременно один POST и error outcome при lost response/408/503/307.
Старые double-POST RED — история до последующего GREEN, не текущий blocker.
При неопределённом ACK нельзя повторять write для «проверки».

### B2: общий владелец synchronized playlist target

Один registry ownership на нормализованный target/VL для normal fetch→apply и
add→ACK commit→readback. Atomic target checks, сохранение local-only occurrences,
ACK progress до следующего batch. Regression coverage включает блокированный
финальный readback, waiting cancellation, error release и independent targets.
Target names не заменяют ID/ownership; live account mutation acceptance не выполнена.

### B3: сеть, URL/cipher, cancellation и наблюдаемость

- Каждый Innertube transport hop удаляет Cookie/Authorization вне HTTPS
  music.youtube.com:443; registerPlayback проверяет initial origin.
- NewPipe suspend IO bridge владеет Call/response и отменой;30s request/extraction
  budget. Player-JS HTTP calls30s. Stream resolution90s вместе с prep/retries/backoff;
  собственный deadline даёт failure, caller cancellation распространяется.
- Pinned cipher configs5203c085/alias,ec429320 и новый device21090930;
  matching STS, fail-closed n transform, direct URL с n получает transform.
  Cached unknown player обновляется ограниченно; failed/cancelled WebView retired.
- STS/PoToken memo в одной resolution, включая null, visitor binding проверяется
  после await. URL не мутируется добавлением full-file range query;
  Media3 Range/itag/cache representation protections сохранены.
- Новый21090930 mapping — RG(5,5449,INPUT)/xa/STS20738 из pinned upstream
 936415767057b5ad74ad1591a2c4fea2c55d9321; GPL attribution сохранена.
  Bundled asset/production parser regression RED→GREEN.
- Release logging содержит public player hash, anonymous transfer counters и
  DownloadManager flags. Counter progress ограничен5s; closed не выдаётся за
  completed. Новые сообщения не содержат ID/title/URL/credentials/error messages.

Delta14октября относительно source manifest d6a5530f...13октября — ровно5files:
player_configs.json, SignatureCipherManager.kt, DownloadTransferMetrics.kt,
DownloadUtil.kt и BundledPlayerCipherConfigTest.kt. Остальная техническая работа
предыдущего запуска сохранена.

## Проверки и пределы доказательства

| Source/date | Проверка | Результат |
| --- | --- | --- |
| d6a5530f...,13октября | Innertube whole suite |104total:90PASS,0FAIL,14liveSKIP |
| d6a5530f...,13октября | Stable Core/Preview Core/Stable Full whole suites |438PASS каждый; вместе с Innertube1404PASS,14liveSKIP |
| d6a5530f...,13октября | Full minified release source assembly |PASS |
| c133ad3e...,14октября | Stable Core/Preview Core whole suites |439PASS каждый,74suites каждый |
| c133ad3e...,14октября | Full download/cipher selection |61PASS,19suites; не весь Full suite |
| c133ad3e...,14октября | Последний local total |939PASS,0failures/errors/skips |
| c133ad3e...,14октября | Both Core release lint |0errors; старые340/338warnings и3hints каждый |
| c133ad3e...,14октября | Source manifest/APK hash и diff check |Совпали; diff check PASS |

Независимые reviews: B1/B2/B3 и две targeted14октября без блокирующих findings.
Aislop Kotlin не поддерживает; native stack и ручной review, CLI score не заявлен.
Translation audit13октября:51locales/580keys/0defects; новых UI strings14октября нет.

Synthetic performance13октября:7paired runs, одинаковые2×25ms optional stages,
3attempts и750ms total backoff. Optional calls6→2; Stable Core median908.48→802.58ms,
tail911.82→806.08ms; warm memo~0.008ms. Это fixture overhead, не живой HTTP count
и не Mbps. Device body samples14октября не имеют сопоставимого старого baseline.

## Phone snapshots: что действительно получено

1. Native Preview и fresh Stable backup созданы и проверены CRC/SQLite/FK.
   Stable copy восстановлена только в Preview. Обязательно учитывать song.db-wal:
   после restore hashes всех таблиц совпали, кроме511song.dateDownload flags,
   сброшенных ожидаемо из-за отсутствия аудио в backup. Другие song fields,
   playlist occurrences и очередь совпали. Финального Stable-after comparison нет.
2. На точном release source две разные download задачи достигли COMPLETED с
   bytes=contentLength:3433755 и4605080. HTTP body:13416ms/255944bytes/s и
   801ms/5749163bytes/s. Request→first byte856ms и609ms. Обе больше1MiB.
3. Недоступные catalog entries дали конечный UNPLAYABLE/REQUEST_ERROR и0bytes;
   одна измеренная ошибка около11s. Это не доказательство общего отказа.
4. Первый полный файл запускался после cold start без default network;
   воспроизведение и middle seek работали. Near-end seek затем вернулся к началу,
   совместимо с repeat; отдельный EOS/слышимость не зафиксированы.
5. Отмена повторного download файла2 дала STOPPED/stopReason1 и114688committed
   bytes. После restart ручной повтор использовал122880/4605080bytes.
   **Последний capture — DOWNLOADING. Его завершение НЕ подтверждено.**
6. Перед новой паузой восстановлены исходные airplane/Wi-Fi/mobile-data flags.
   VPN configuration исполнитель не менял. После паузы телефон не читается.

Ошибки тайм-аутов, исходный403 и unknown player наблюдались раздельно. Владелец
восстановил рабочую сеть; после добавления конфигурации появились полные transfers.
Нельзя объявить cipher ротацию единственной причиной всех старых403 или обещать
универсальную скорость. Не учитывать отсутствие свежего capture как PASS.

## Приватные свидетельства и восстановление

Все приватные файлы вне Git:
`C:\Users\bage\.codex\tmp\outertune-phone-20261014`.

- `preview-before.zip`, `stable-before.zip`, `preview-restored.zip` — native copies.
  В extracts есть DB и WAL; не оценивать backup только по DB без WAL.
- `installed-com.dd3boh.outertune.apk` и
  `installed-com.dd3boh.outertune.preview.apk` — прежние rollback APK.
- `transfer-preview-receipt.json`, `transfer-source.txt`,
  `local-final-verification.json`, `phone-evidence-summary.json` — source/evidence.
- `local-final-matrix.log` и другие build/test logs; raw phone logs/XML остаются
  приватными. `resumed-control-start-log-private.txt` — последняя попытка без итога.
- `radio-before.json`/`radio-after.json` — сохранённые flags; значения совпали.

Backup исходных110dirtyfiles до работы13октября:
`C:\Users\bage\.codex\tmp\outertune-network-20261013-resume`.
Это backup раннего состояния, а не новый candidate. `final-source.txt` там —
manifest d6a5530f199d504e8831ee7ef7477d216e04363fec1c02247ea9e6fc649ea317.

Нативные phone helper scripts находятся в private directory. Не выполнять
старые scripts со Stable package/чужим serial. Не выбирать UI target по прежним
координатам или неподтверждённому названию: открытое меню могло относиться к
предыдущему треку. Cancellation evidence выше относится к повторному файлу2,
не к предполагаемому третьему control. Каждый target подтвердить перед действием.

Toolchains: JDK21 в C:\Users\bage\.codex\toolchains\outertune\jdk21\jdk-21.0.12.1+1;
ANDROID_HOME C:\Users\bage\.codex\toolchains\outertune\android-sdk. Обе переменные
задавать только для процесса; отсутствие ANDROID_HOME уже вызвало один setup failure,
после правильной настройки сборки прошли. Не менять глобальную конфигурацию.

## Порядок продолжения для лучшего результата

### Пока телефон на паузе

Проверить effective instructions, branch/status/worktrees и существование private
receipt/manifest. Сверить current source hashes. При совпадении не повторять
whole matrix и не чинить исторический RED; прочитать выводы939tests/0errors.
Доступная локальная работа этого source завершена. Если появился новый независимо
доказанный дефект, работать только в B3: воспроизведение → root cause → минимальный
fix → regression → соответствующие checks/review и новый source receipt.
Не создавать speculative cache eviction, hot-proxy overhaul или новые функции.

### После явной доступности телефона: закрыть B3

1. Сверить установленный Preview package/signer/APK с receipt. Снять итог
   последнего resume и подтвердить полный файл2 офлайн; проверить первый файл после
   отказа/отмены. Зафиксировать EOS, restart и отсутствие corrupt representations.
2. P0-12/P1-04..06: mixed queue10–20jobs с completed/active/new/unavailable,
   concurrency1→2→3; корректные new/skipped/failed counts, no duplicate jobs,
   изоляция ошибки, UI responsiveness и offline outcomes. Только owned test data
   в Preview; никаких пробных account playlist mutations.
3. P1-07..09/P2-05/06: один controlled missing file, loss/return of network,
   ограниченный fresh retry, batch cancellation, background/return/process stop.
   Не трогать общие external media и чужие completed downloads.
4. Повторяемые cold/warm measurements при одинаковых quality/route/cache и
   parallelism. Разделить preparation, first byte и body rate; несколько runs,
   median/tail. Не смешивать одно-byte validation, cache hits и whole download.
5. При новом403 собрать stage/client/current player/URL lifetime без секретов,
   исключить stale URL/JS, проверить pinned config и реальные whole bytes.
   Проверить актуальный proxy/VPN route; избегать бесконечных одинаковых retries.
6. Fresh native Stable export и data/playlist/queue comparison с pre-test snapshot;
   изолированная Preview не должна затронуть Stable. Обновить ledger/plan/Issue16.
   B3 DONE только после обязательных PASS. Иначе precise FAILED/WAITING_DEVICE.

### Затем последовательно B4 → B5 → B6

B4: полный source playlist/continuations, batch50, корректный owned target,
ACK commit/restart, bounded readback и cancellation; ambiguous write не replay.
Обязательное live acceptance — только с предусмотренной disposable owned целью
и разрешением владельца. B5: повторный локальный MediaStore поиск BETA;
URI grants/папки/данные сохранять, Root defect установить перед исправлением.

B6: собрать две подписанные Core installation identities одинакового принятого
source; package/cert/version/16KiB alignment/digests, native backup/rollback,
Full source-buildability, нужные unit/lint/translation/runtime gates. Проверить
CI/Issues/release text и remote asset digests. Публикация только при соблюдённом
gate/разрешении; Stable promotion и v93 сами не открываются. F1–F3 позже,
не параллельно незакрытым обязательным задачам.

## Что считать действительно хорошим итогом

Пользователь получает целые offline файлы с seek/EOS, предсказуемую очередь1–3,
реальную отмену и безопасный retry/resume; ошибка одного item не ломает остальные.
Данные/occurrences/queue и обе подписи сохранены; неоднозначный business POST
не повторяется. Производительность показана воспроизводимыми измерениями;
доставка содержит проверенные APK и честные ограничения. Каждый PASS относится
к точному source/APK и фактическому тесту. Issue16 сейчас OPEN/needs-device-check;
она обновлена14октября. Никаких фиктивных закрытий или публикации до готовности.
