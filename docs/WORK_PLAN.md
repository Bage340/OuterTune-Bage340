# Живой план OuterTune-Bage340

> Для исполнителя: сначала полностью прочитать [ENGINEERING](ENGINEERING.md).
> Выполнять план по одному пункту через применимый workflow executing-plans;
> конкретный запрос владельца определяет разрешённый объём. Архивные планы не
> разрешают продолжить задачи или параллельно реализовывать следующие пункты.

**Обновлено:** 2026-10-22. **Режим:** телефон временно забран, PAUSED. Приоритет S1 — подготовить Stable из native-accepted Previewd74f94bf… (1830PASS,4native playback+UI rename/cold restart/restore,all table hashes/settings preserved). Подписанный APK поставить только после возврата и fresh Stable baseline. Новый stale-item slice имеет3RED, сохранён отдельно и не включается в этот Stable candidate. Commit/push для нового protected signing запрошен отдельно; без ответа не выполнять. Release/version/tag не менять.
**Цель текущего запроса:** не останавливать работу после освобождения телефона; исправлять доступное локально, подготовить базу/сводку следующих этапов и поддерживать план/GitHub.
**Телефон:** PAUSED по последнему распоряжению после return7. Никаких ADB/devices/logcat/backup/import phone helpers до явного возвращения. Last verified Stable1b294cd0…/Previewd74f94bf…,wifi1/mobile1/airplane0; final Preview ALL table hashes/settings preserved,integrity/FK PASS,active0; owned processes stopped. Это последний snapshot, не fresh Stable DB. Пользователь может менять Stable; старый backup не восстанавливать.
Fresh installed hashes/радио и native Preview backup проверены;
B4 account test отдельно разрешён: только новый owned disposable playlist,
существующие remote playlists не менять. Публикация Stable автоматически не разрешена.
**Архитектура:** существующие Android/Room/Innertube/Media3 механизмы; корневые
исправления без переписывания библиотеки и без изменения signing/version.
**Стек:** Kotlin, Compose, Room, coroutines, Ktor/OkHttp, Media3; версии брать
из текущих Gradle locks/configuration, а не из старых заметок.
**Спецификация:** решения владельца, записанные ниже, и ENGINEERING.

## 1. Единственный текущий пункт и порядок

**Новый первый пункт S1 — Stable из принятой рабочей Preview.** Использовать exact
accepted source28files/12222d62…10c6 (Previewd74f94bf…), а не новый непроверенный код.
Все28source hashes сверены;3начатых stale-item tests с подтверждённым runtime RED
сохранены private return8 и временно убраны из candidate без потери. Локально
Stable signing properties отсутствуют; protected GitHub signing требует нового
явного commit/push согласия, отдельный async вопрос отправлен. Пока можно проверить
Stable flavor build/lint и подготовить manifest/rollback/install checklist offline.
Никакой смены версии/тега/релиза и никакой установки до возврата телефона.
После source freeze/signing preparation продолжать B8 stale-reference по плану,
держать frozen Stable candidate отдельно. При возврате сначала fresh Stable state/
backup/current installed signer/hash/no active downloads, затем signed in-place
update и сохранность данных/settings, только после этого следующие phone tests.

**Продолжение после return6:** телефон оставлен доступным. Текущий B8 slice — rename
и extension publication. Исходный accepted checkpoint27files/1794PASS/Preview0d795894…
сохраняется отдельно; его native PASS не переносить на новый source. Rename tests
дали2runtime RED: отсутствие producer snapshot и stale Room title принят вместо
нового имени. Следом тесты реального ExoPlayer, включая synchronous transition
callback в QueueBoard.setCurrQueuePosIndex: bypass не должен публиковать metadata,
обычный append/extension должны давать один финальный full members snapshot.
Для теста заменить внутреннюю service-provider dependency на Player-provider;
public MusicService constructor/persistence preference policy сохраняются. Это не
mock/Unsafe service и не новая зависимость. Сначала неизменённая семантика/RED,
затем минимальный guard/batch по доказанным routes, проверка ошибок и полноценный
source-bound gate. Stable/remote account/release/version/tag/commit/push не трогать.

**Текущий пункт: B8 — ordered writer и revision-validated init GREEN/установлены,5native scoped PASS на Preview0d795894…. Далее mutation без enqueue (rename), extension intermediate metadata и old-board callbacks. B3R/S0 — DONE scoped; B9 native cold/rapid PASS на новом APK, call/route проверки не заявлены. B7/B4 device gates отложены; B10 shared retry включён в установленный checkpoint1794PASS, automatic triggers ещё не подключены. Весь B8 не DONE.**

**Продолжение22октября, без телефона — B8 persistence ACTIVE.** Текущий цельный slice:
1. Regression tests на detached immutable state, blocked old write → new shuffle →
   final drain, repeats/Room close-reopen, failed write rollback/retry и bounded coalescing.
2. Один service-owned QueueSaveCoordinator вместо независимых DEFAULT jobs/5s
   PriorityQueues. Pending state — latest queue metadata/order и только changed members,
   coalescing по существующим queue IDs, не неограниченная очередь snapshots.
3. Snapshot снимается до IO dispatch; full member writes, order/prune/delete и final
   metadata идут через один worker/Room transaction. Shutdown ждёт принятые writes;
   position update не переписывает все song maps. Existing uninitialized-empty guard
   сохраняется. Failure видна caller/reporter, не silent detached exception.
4. Targeted tests → независимый review → source-bound matrix/build/lint/SDK. Телефон
   PAUSED до явного возвращения. Commit/push/release/version/tag не разрешены этим slice.
Ruling: overlapping init/generation — отдельная часть после writer/drain, не скрытое
обещание текущего фикса. Не менять Main↔runBlocking playQueue/init архитектуру без
отдельного regression. B10 triggers доступны после этого приоритетного slice.

**Более позднее распоряжение22октября:** телефон вновь возвращён. Read-only identity
подтвердила прежние Stable1b294cd0…/Preview0269333d…и fresh wifi1/mobile1/airplane0.
Штатный новый Preview backup return5-before:2965songs/4playlists/19queues/3102maps,
CRC/SQLite integrity/FK PASS. Перед установкой нового writer candidate закончить
локальные gates; телефон больше не PAUSED. Старые PAUSED записи ниже исторические.

**Самое позднее распоряжение после return5 acceptance:** телефон снова оставлен
владельцу, PAUSED; никаких ADB/import phone helpers до возвращения. Проверенный
writer Preview23dfa6a8…установлен,4native PASS и все table hashes/settings неизменны.
Owned processes уже остановлены; последующее ожидание завершило только GitHub readback.
Далее offline init/generation slice (новый source не выдаётся за установленный):
- QueueSaveCoordinator: accepted revision + flush receipt, rejected closed enqueue
  не меняет revision. QueueInitializationCoordinator: один Mutex для всех init callers,
  flush перед Room read, stale version не коммитится, cancellation/failure не чистят board.
- MusicService: убрать Main runBlocking init из playQueue и перенести его внутрь
  существующего Main queueLoadScope; lazy play init пропускается после уже законченного
  init. Startup тоже lazy forceReload=false; внешний guard недостаточен при mutex wait.
  Default explicit reload для MaxQueues/post-scan/download scan сохраняется. Commit только
  на Main, при актуальной revision и живом serviceJob; никакого commit после destroy.
- Tests сначала: blocked writer/read, overlapping init и lazy skip, newer UI state
  во время read, cancel/failure/stop. Затем review и source-bound matrix/build/lint/SDK.
- Не менять shared masterQueues identity и не заявлять решённым retained extension
  saveToDb=false edge без его отдельного regression. Никаких новой версии/публикации.

После подтверждения, что телефон забрал, владелец новым сообщением явно вернул его
в работу. Signed sourceffd4fd2 содержит принятую B3,
но НЕ последующие локальные исправления B9/B8/B10. Stable обновлена без clear/restore:
installed hash1b294cd0…совпал; fresh native backup до, после и после cold launch
CRC/quick_check/FK PASS, все таблицы и settings неизменны,17queues/3269occurrences.
Stable current-route acceptance: control10 full3795507bytes4.167/1.515/1.335s
(median1.515s), cold-process4.701s; controls4/9 full4159651/5846863bytes
2.383/2.802s. Все6transfers network-from-zero, bytes/finite range совпали;
body494..1225ms, wifi1/mobile1/airplane0 и VPN не менялись. Финальный native export:
каждая исходная строка сохранена, обе queue tables/settings неизменны,
0active sentinels; добавлены только own song3/playlist1/map3/format3.
GitHub план обновлён без публикации: B8 [#18](https://github.com/Bage340/OuterTune-Bage340/issues/18),
B9 [#19](https://github.com/Bage340/OuterTune-Bage340/issues/19), требования внесены
в #8/#10/#12/#16. В текущем release inventory только исторический v91;
существующего v92 Preview release нет. Не менять v91 и исторический v92 tag.

Пара из CI39577214902 получена; archive digest, SOURCE_COMMIT, SHA256SUMS,
CRC, package/version92/non-debug/non-testOnly, sole original signer,16KiB alignment
и R8 B3 guard strings PASS. Stable APK1b294cd060d0ee4cb3f6e017ead8135380834971d269415a9fbd611da3c80feb;
Preview APK2d542b81b8faa3d9e3333306f81c9dac8e9acf6b3865fe983505aa49f789ab4f.
Private signed-pair-offline-receipt.json, phoneUsed=false/installed=false/published=false.
Это offline receipt на момент получения, не текущее состояние установки.

### Исторические checkpoints до последнего возвращения телефона

Следующие snapshots сохраняют старые hashes/radios/counts и прежние ожидания.
Актуальные установленные APK и PAUSED определяются сводкой в начале и последним
журналом, а не этими предыдущими состояниями.

Перед освобождением телефона: три полных сетевых Preview downloads на текущем
неизменённом маршруте3795507bytes каждый —7.615/5.011/1.949s, median5.011s;
само тело1237/2413/1120ms, VISIONOS, finite0/3795507. Это не сравнение с
вчерашним другим маршрутом и не скорость ещё не обновлённой Stable.
Финальный native Preview export:18queues/3101occurrences точно, все остальные
таблицы кроме own song/format и все preferences неизменны; менялась только own
control10 song row, active sentinel0, radio0/0/1 сохранены. Все phone jobs завершены.
Private phone-release-result.json PASS относится к предыдущему освобождению;
после нового возвращения Stable update выполнен. Подробный журнал ниже.
CI/APK проверять локальными SDK tools без phone helpers: даже скрытые ADB
devices/radios в import запрещены во время паузы.
Историческая B3 приёмка20октября остаётся DONE для того маршрута и Preview APK,
новый speed symptom21октября проверен отдельно: B3 доставлена в Stable,
шесть полных загрузок трёх controls успешны на текущем маршруте.
Пауза20октября снята прямым продолжением и возвращением телефона21октября.
Подписанный CI run39484840033 завершился failure на cancellation regression.
Причина21октября воспроизведена: тест ожидал точный16KiB prefix при произвольном
размере HTTP read. Controlled3KiB reads дают допустимые18000bytes и исходный
assert RED(expected16384/actual18000). Исправлен только тест: сохраняется непустой
partial prefix, resume Range начинается ровно с него, итоговое аудио byte-exact;
проверяются обычные и3KiB reads.19tests×3variants=57PASS. Production не менялся.
Разрешённый source commit7e0d939626db9620838c720ef5565c5d714715a3 (151file,
122non-MD; app production прежний, дополнительный CI gate/test) создан и отправлен
в codex/fix-scanner-library-l10n. Релиз/версия/исторический тег не менялись.
Локальный Stable APK20октября был unsigned и не устанавливался; подписанная CI
Stable21октября теперь установлена. Прежний APK сохранён приватно для отката.
Исторические20октября before/guard backups stable-b3-update-before и stable-b3-update-guard:
CRC/quick_checkOK/FK0,2983songs/3playlists/17queues/2331occurrences.
Private checkpoint: C:\Users\bage\.codex\tmp\outertune-stable-b4-20261020,
signed-ci-state.json/source-commit-receipt.json. Failure logs39484840033 разобраны,
test-only исправление проверено; новый source-bound signed CI/artifact/source/cert/
16KiB/hash PASS. Намеченные тогда fresh Stable backup, update-r без clear/restore
и post-export data acceptance теперь выполнены при последнем возвращении.
B4 разрешена только на новом test playlist, но device test ещё НЕ начат. Новые
требования21октября перечислены ниже; локально продолжать по текущему пункту B10.
Проверка CI rejection gates6PASS, translation51/580/0defects;
адресный Aislop0.18.1 для Python scripts:0findings, Ruff format/lintSKIP.
Перед текущим обновлением21октября: Stable была4e8a6435… (без B3), Previewafe11eba… (B3);
wifi0/mobile1/airplane0 — текущий выбор владельца, не переключать обратно на вчера.
Новые native snapshots CRC/quick_checkOK/FK0: Stable2983songs/3playlists/
17queues/3121occurrences; Preview2965/4/18/3101. Свежие owner changes сохранять.
Один адресный Astra low анализ завершён: ведущая гипотеза delivery mismatch,
новый mobile route затем измерен3раза в Preview; по необходимости разделить missing total/
preparation/тело/cache IO. Оснований ослаблять incomplete-file guard нет.
B4 готова к device acceptance после первого приоритетного пункта; владелец явно
разрешил отдельный новый тестовый YouTube Music playlist, >50tracks/repeats/cancel/sync.
Одновременно один основной ACTIVE; единственный адресный Astra low analysis для
B3R уже завершён, не запускать повторно. После освобождения телефона владелец
разрешил идти дальше по локальным этапам, сохраняя device gates незакрытыми.
Приёмка B3 и ограничения: [итог20октября](V92_B3_RANGE_ACCEPTANCE_2026-10-20.md).
**Установленный кандидат:** source117 с finite download-only Range/HTTP EOF guard,
manifest1618e8d919c4d1b81a45e39f6261ae6b70471babd10d0f0b3085377c06a02540.
Matrix506×3=1518PASS,81suites/variant,0fail/error/skip; Core lint0Error/Fatal
(340/339Warnings+3Hints), minified Preview SUCCESS9m49s. Private range-preview.apk
SHA256afe11ebafedf53b1050e331092072e5796e3266a3d544d7d7edc183cd34abdb1.
Original Preview signer/package/version92/16KiB/R8 guard strings PASS; update-r
без clear, extracted installed hash MATCH19и20октября. Дополнительные androidTest
fixtures не меняют release production source; Android storage6+cipher2=8PASS.
После release matrix добавлен только403 regression:19Range tests×3=57PASS;
финальный source121 manifest43ac98168e8730c278cd831cd7aedf4b1abd97685852e9c30214239bdcfd440d.
Все116остальных файлов исходного117manifest неизменны; четыре новых androidTest
файла и расширенный unit test не входят в установленный release APK.
Предыдущий проверенный checkpoint18октября: manifest7fbc6023…e462b6,
483×3=1449PASS, оба Core lint0Error/Fatal, Preview APK30b737…ddaed9c.
Он сохранён private как baseline. Telemetryad49…сохранена как slow-body baseline;
текущая installedafe11…; публикации нет. Production/test review предыдущего source
не переносится автоматически на новую правку.
**Предыдущий установленный baseline (сохранён для отката):** source114/manifest7fbc…/APK
30b73774a4d3e868041395d615b76f8ccbe3dd86a9d15292466ad5874ddaed9c.
Fresh native snapshots integrity/FK PASS; original3completed сохранены;
parallelism1, radio flags0/1/1, VPN не переключался. Текущий batch3 доказал
body/resolution peak3; собственные controls4/9/10 полностью готовы и прошли
offline seek/EOS. После force-stop в теле442368bytes сохранены, остаток3353139
докачан точно. Готовность fixture9/11: два заведомо недоступных — конечный отказ.
Разрешённое recovery выполнено:18исходных очередей/3101вхождение точно, включая
ID/порядок/повторы/shuffle; два post-export с cold restart и третий финальный
экспорт подтвердили сохранность всех остальных свежих таблиц/settings.
Stable APK неизменна; два сегодняшних read-only export совпали по всем таблицам
и settings. Отличия от вчерашнего Stable — подтверждённое владельцем использование
до подключения телефона, включая замену очереди796→6; они сохранены без отката.
**S0 gate, выполненный при последнем возвращении телефона:** fresh native Stable
backup/CRC/quick_check/FK и settings; использовать проверенную signed CI пару
sourceffd4fd2, не подменять более поздним dirty source без новой валидации;
update-r без clear, installed hash, fresh post-export/all-table/settings сравнение
и cold launch. Не восстанавливать старые Stable данные и не заменять их Preview.
Private rollback APK и актуальный backup сохранить. При signature/code refusal
остановиться без uninstall/version bump. Локальная сборка20октябряSUCCESS3m30s,
но unsigned: оригинального Stable keystore/properties локально нет; не установлена.
Владелец отдельно разрешил commit+push проверенного кандидата в текущую рабочую
ветку для CI с прежним защищённым Stable key; наличие нужных protected secret
names подтверждено read-only GitHub metadata (значения не читались). Это исключение разрешает source
integration только ради подписанной сборки, не release/tag/version change.
Один свежий независимый Sol review выявил fail-open `! grep` в Bash CI identity
gate. Исправлено на explicit if/exit1; новый native Bash regression6cases дал
4RED на старом gate, затем6PASS,0SKIP. Проверка идёт до signing step. Review
подтвердил снятие blocker; новых Critical/Important findings нет. В signedffd4fd2
App/Innertube production прежний относительно принятой B3; delta только CI+его тест.
**Скорость:** matched full-network median100.268→1.410s,71.11×; точные bytes,
тот же VISIONOS/itag251/HIGH/parallelism1, VPN не тронут. Не универсальная гарантия.
Notification-question отправлено и принято владельцем. Все три offline/seek/EOS PASS.
B4local завершена18октября; device/account приёмка ещё не выполнена, разрешение
на isolated test получено20октября. Новый порядок21октября — в таблице ниже;
не объявлять следующие gates пройденными заранее. F backlog после багов.

### Следующий запуск: текущий безопасный порядок

1. Прочитать ENGINEERING/этот план, сверить настоящий dirty worktree:
   C:\Users\bage\.codex\worktrees\scanner-library-l10n\OuterTune,
   codex/fix-scanner-library-l10n, HEADffd4fd2aac24d3fc3cb0aae23e281b3a50e961b6.
   Final receipts — private outertune-range-20261019/final-b3-acceptance.json и
   final-preservation-result.json — историческая B3. Текущие phone receipts:
   outertune-device-20261022-return5, installed Stable1b294cd0…/Preview23dfa6a8….
   Не заменять main кодом.
2. Телефон снова PAUSED после return5. B8 system resumption native2PASS на новом
   установленном writer Preview23dfa6a8…; producer-thread detached snapshots,
   ordered owner и shutdown drain прошли1767unit PASS/build/lint/SDK. Следующий
   offline приоритет — init/revision: serialized restore после flush, stale read
   не перетирает принятую новую revision, startup/play lazy skip, отмена/destroy.
   Далее отдельный extension intermediate-metadata gate, без скрытого обещания fix.
   Независимый B10 shared retry slice завершён локально; далее доступны first audio
   byte download trigger и actual new listening occurrence/repeat, manual-source
   guard и согласованный offline cache. Same-text/no-write/failure-backoff foundation
   проверен; реальные automatic triggers пока не включены.
   B8 init/extension/reboot остаются отдельными открытыми подшагами,
   локальный фикс invalid-position не объявляет весь lifecycle безопасным.
   Сохранить dirty worktree и backups; не повторять проверки без source delta/причины.
3. Для S0 commit/push проверенного кандидата и CI были явно разрешены и выполнены.
   CI SUCCESS, signed Stable update и all-original-row/
   settings/cold acceptance выполнены,6full network transfers на3controls PASS.
   B4 account writes — только в новом явно разрешённом owned test playlist.
4. B4 permission получено20октября; после приоритетных B9/B8/B7 доступна account
   приёмка. Существующие remote playlists не редактировать.
   Проверить новый playlist,
   >50ordered occurrences, повторы/set IDs, progress/cancel/readback/restart/normal
   sync. Локальные transport/Room fixtures не доказывают server policy/readiness.

### Подготовленная база следующих шагов после освобождения22октября

| Этап | Уже имеющаяся проверенная основа | Следующий конкретный шаг без телефона / последующий device gate |
| --- | --- | --- |
| B8 resumption | Старый Native RED Room=true/Player=false исправлен; Preview0d795894…даёт2cold system resumption PASS и ещё1PASS после разрешённого physical reboot/unlock; post-reboot backup matched all tables/settings,mode=true | Own single-song queue/stopped-before-reboot доказывает scoped mode, не multi-occurrence permutation/in-flight process death. Не повторять без причины; широкой lifecycle приёмки ещё нет |
| B8 persistence | Ordered detached snapshot/drain owner и revision-validated serialized init реализованы; SQL barrier/real Room close-reopen/repeats/rollback/coalescing и init/stop/cancel/stale tests PASS; full1794PASS, Preview0d795894…установлена | Extension intermediate metadata, old-board callbacks и mutation без enqueue отдельно открыты. Native mode/Play регрессии не доказывают все гонки init на устройстве |
| B7 live setting | Настоящий Media3 manager/cache regression1→3→1→2→3,16KiB/32KiB resume и4byte-exact COMPLETED уже GREEN | Подготовить только native UI/session сценарий с3owned downloads, исходным cap и offset/bytes receipts; запускать после возврата телефона. Повторно менять production setter без нового RED не надо |
| B4 account | B1/B2 no-replay/ownership + bulk/pagination/Room tests GREEN; permission только на новый test playlist | Использовать существующие helper/ACK/readback пути; >50occurrences/repeats/cancel/restart в Preview. Не извлекать cookies из backup для обходного desktop account теста |
| B10 retry owner | Shared nonforced UI/current/prefetch/automatic owner реализован;106lyrics tests, fresh-negative/duplicate/Retry-state RED→GREEN, forceRefresh bypass сохранён; входит в установленный writer checkpoint1767PASS | Actual first-byte/listening triggers ещё нет. Retry state проверен для отсутствующей строки, не phone UI с existing negative cache |
| B10 triggers/cache | Download upstream вложен между outer downloadCache и inner playerCache; PlayerConnection реактивно читает Room lyrics вне main | First-positive-read для network и player-cache copy; один owned work token переживает cap/resume. Listening — actual isPlaying + occurrence/repeat. Не использовать ShowLyrics/QUEUED/COMPLETED как старт и не добавлять расходящийся sidecar cache |
| F5/F6/F7 | DownloadGridMenu и native importer уже существуют; controlled imports1new+2new реально приняты | F5 — visible disabled downloaded action/точный label; F6 — полноценный export→import round-trip, не второй importer; F7 — explicit outcomes/progress/cancel, Unit/skip фонового refresh не считать успехом |

Все эти строки — база и критерии, не выполненные features. Приоритет сохраняется:
текущий B8 локальный корень → доступные B8/B7/B4 gates → B10; затем остальные
доступные локальные подшаги по очереди. F9 остаётся самым последним. Телефон PAUSED.

Подробные B3 fixtures/private paths/границы: [checkpoint15октября](V92_B3_CONTINUE_2026-10-15.md)
и [ledger15–16октября](V92_NETWORK_PHONE_2026-10-15.md). Это исторические
device snapshots; текущие source/режим/исключения21октября определяются здесь.
B1/B2 не переоткрывать по старым RED. Commit/push для signed B3 выполнены;
поздние B9/B8/B10 остаются dirty, не отправлены. Публикация/версия/tag не менялись.
Нужная приёмка — [PHONE_TEST_PLAN](PHONE_TEST_PLAN.md).

| Порядок | ID | Пункт | Статус на 2026-10-21 |
| --- | --- | --- | --- |
| 0 | D0 | Свести правила, обновить план и вход для новых чатов | DONE — документация проверена; код не изменён этой задачей |
| 1 | B1 | Закончить запрет повторной отправки remote mutations | DONE — socket single-send + error outcome, Innertube GREEN, review |
| 2 | B2 | Закончить общее владение целью синхронизации/добавления | DONE — shared-target/Room 36 PASS, targeted review |
| 3 | B3 | Завершить сетевой аудит и медленные/падающие загрузки | DONE — finite Range71× на matched route, partial/offline/batch1–3/storage/cipher/data acceptance; ограничения в итоговом отчёте |
| 3a | B3R/S0 | Актуальная медленная сеть; правильный подписанный кандидат в Stable | DONE scoped — Stable1b294cd0…установлена; cold/warm6full transfers на3controls, исходные данные/settings сохранены; не гарантия всех CDN |
| 4 | B9 | Нажатие Play/Pause с анимацией, но без запуска и ошибки | Частичная device приёмка5PASS на Preview0269; добавлены cold UI start и rapid/reconnect; call/route не заявлены |
| 5 | B8 | Сохранение shuffle при закрытии, process death и перезапуске телефона | ACTIVE offline — новый native RED: system resume теряет Player flag при Room=true; фикс ещё не принят на устройстве |
| 6 | B7 | Мгновенное безопасное применение download parallelism во время batch | WAITING_DEVICE — существующий immediate setter; реальный Media3/cache1→3→1→2→3/cancel/resume byte-exact PASS |
| 7 | B4 | Завершить добавление всего remote playlist в собственный synchronized playlist | TODO device — local GREEN; новый test playlist разрешён20октября |
| 8 | B10 | Автотексты при фактическом старте скачивания/прослушивания, актуальный offline cache | ACTIVE offline — storage foundation GREEN; bounded owner/manual protection перед auto triggers |
| 9 | B5 | Проверить повторный сбой локального поиска, особенно BETA | TODO — новый корневой дефект пока не установлен |
| 10 | B6 | Интеграция и проверенная Preview-пара v92, GitHub и честные notes | TODO — явно разделить стабильное и нестабильное/непроверенное |
| 11 | F5 | Видимый disabled download action «Трек загружен» для готового файла | TODO — после bug gates |
| 12 | F6 | Довести доступный импорт треков из существующего экспорта | TODO — проверить уже существующий LibraryTransferHost, не дублировать |
| 13 | F7 | Настройки текстов: синхронизировать тексты всех скачанных треков и пересобрать cache | TODO — на общем refresh из B10, progress/cancel/итоги |
| 14 | F8 | Добавить YouTube Music playlist прямо в библиотеку | TODO — проверить существующий bookmark action, без clone/remote write |
| 15 | F1 | Клонирование YouTube Music playlist в новый свой local/synchronized | TODO — отдельная операция от F8 |
| 16 | F3 | Поиск дублирующихся треков | TODO — безопасный read-only обзор |
| 17 | F2 | Все доступные песни исполнителя с фитами/коллаборациями | TODO — честный охват каталога |
| 18 | F4 | Качество офлайн-файлов/гибридное сохранение | TODO — увеличение bitrate не восстанавливает качество |
| 19 | F9 | Отказоустойчивость и оптимизация всего приложения без регрессий | TODO — САМЫМ ПОСЛЕДНИМ после всех остальных пунктов |

Приоритет21октября: B3R/S0 → B9 → B8 → B7 → B4 → B10 → B5 → B6 →
F5 → F6 → F7 → F8 → F1 → F3 → F2 → F4 → F9. Сначала сеть, возможность
воспроизведения и сохранение состояния; затем остальные исправления и функции.
F9 всегда последняя. Старые ID не перенумеровывать. По последнему запросу владельца
локальные этапы выполнять последовательно, device gates не закрывать. Баги приоритетнее функций.
Каждый пункт допускает внутренние
шаги и проверки одной области, но закрывается самостоятельно. Внешний сбой YouTube
не делает приложение «исправленным»: нужен корректный конечный результат или
конечная понятная ошибка с сохранёнными данными и работающей повторной попыткой.

## 2. Перед продолжением: найти настоящий кандидат

- Основной checkout на момент этой записи: `main`, HEAD
  `b7f0b8ff5763c3f9b038925129da457b621c68ef`. Это не ветка последних сетевых правок.
- Незавершённый кандидат: managed worktree, ветка `codex/fix-scanner-library-l10n`,
  HEAD `7e0d939626db9620838c720ef5565c5d714715a3`: прежние source changes
  закоммичены и отправлены для подписанного S0 build. После паузы/возобновления
  AGENTS/WORK_PLAN меняются локально; проверять свежий status, не терять diff.
- Найти путь командой `git worktree list --porcelain`, проверить status/diff и
  даты логов. Не делать reset/clean, не заменять эту ветку старым main и не
  переносить весь dirty-код вместе с обновлением документов.
- В основном checkout есть прежний untracked `.apk.idsig`: не считать его мусором
  и не добавлять в commit документации. Оба checkout получили общие правила/план;
  это не означает совпадения их исходного кода.
- Сначала сохранить текущий patch/приватные исходники, определить фактические
  изменённые файлы и проверить, не появились ли новые изменения после записи.
  Все факты в этом разделе — снимок, а не замена свежему осмотру.

## 3. Решения и ограничения, которые нельзя потерять

1. Сохраняем `0.11.1`, code `92`, `v92`, тег `0.11.1-v92`; не открываем v93,
   не меняем подписи, не перемещаем тег ради очередной сборки.
2. Владелец 2026-10-12 отозвал GitHub Stable. Удалена запись релиза, исторический
   тег и rollback APK сохранены. Это не удаление Stable приложения или его данных.
3. Дальнейшая поставка — один Preview prerelease с двумя Core APK одинаковых
   исходников: прежний Stable package/cert для обычного использования и отдельный
   Preview package/cert для тестов. Full сохраняется в исходниках. Точная матрица
   и подписи в ENGINEERING; новая пара текущего dirty-кандидата ещё не опубликована.
4. Для объективной проверки — свежий штатный backup Stable → Preview, перед этим
   независимый backup Preview. Не импортировать старый snapshot в активно используемый
   Stable. Не переносить Android private directories/caches/URI grants между apps.
5. После временной паузы владелец2026-10-15 явно сообщил «Телефон вернул»;
   снова разрешена приёмка B3. При новой паузе запрещены любые обращения к
   устройству, включая чтение. Account writes и вмешательство в Stable не
   разрешены этой приёмкой; permissions не переносятся на новые функции.
6. Переносимый плейлист-источник и новая пользовательская цель могут иметь одинаковое
   имя. По имени выбирать цель нельзя; использовать source/target IDs и ownership.
7. «Синхронизация BETA» в сообщении владельца означает **поиск локальных треков
   через MediaStore**, а не библиотеку аккаунта YouTube Music.

## 4. Исторический снимок D0: доказательства и незавершённое

Приватные логи старого запуска находятся в
`$CODEX_HOME/tmp/outertune-v92-download-fix-20261012/`. В Git хранить только итоги.
Логи ниже — ранее полученные свидетельства; в запросе документации тесты заново
не запускались. Последующие изменения требуют новых source-bound проверок.

| Область | Реально полученное свидетельство | Ограничение |
| --- | --- | --- |
| Network/cipher lifecycle и retries | `network-independent-review-green.log`: BUILD SUCCESSFUL, 32 s; целевая выборка 75 tests, 0 failures; отдельный network review без блокеров | До последних mutation/shared-target правок; не полный matrix и не измерение скорости телефона |
| Playlist base | Ранее helper 14 и Room persistence 6 прошли; Innertube 95 total: 81 executed, 14 live SKIP, включая wire tests | Не доказывает новые race/transport fixes |
| Mutation replay | `mutation-warm-red.log`: 4 socket tests, 3 FAIL; потеря ответа, 408 и 503 дали 2 POST вместо 1; 307 baseline уже давал 1 | Последующий патч записан, итоговый GREEN не получен |
| Shared target | `playlist-sync-mutation-red.log`: 4 новые regression cases упали до исправления | Патч общего ownership записан, итоговый GREEN/review отсутствует |
| Translations | Ранее 51 maintained locale, 580 canonical keys, 0 defects | Числа — снимок; после новых UI-строк аудит повторяется |
| Phone download | Старый APK/source `2662e9...`: preflight прошёл, тело вернуло 403, новый web player не поддерживался | Следующие cipher/network исправления этим APK не проверялись |
| Scanner | Ранее повторный проход показал уже индексированные записи; старые NULL-локальные записи предшествовали проверке | Нельзя объявить новый BETA дефект установленным или удалять старые записи |
| Release | Stable withdrawal подтверждён; прежние CI APK относятся к старым исходникам | Новая подписанная пара dirty-кандидата, её hashes и приёмка отсутствуют |

### Что уже изменено в кандидате, но ещё нельзя считать полностью готовым

- Добавлены pinned player configs для наблюдавшихся `5203c085`/alias и `ec429320`,
  matching STS, fail-closed n-transform и fallback для direct URL с n.
  Upstream configs: ZemerTeam/zemer-cipher commits
  `a293fb91f05a405644a03982e06a280c950200b3` и
  `0e8cb726c5cba0c535ef26db4989045d1fbbc833`; происхождение сохранить.
- Owned HTTP cancellation/response close, retirement failed/cancelled WebView,
  защита от позднего callback; STS/PoToken memo в рамках одной resolution,
  visitor binding; удалён только проблемный VR 1.65.10 fallback, другие сохранены.
- Network observer учитывает смену default network без блокировки VPN extra
  VALIDATED gate. DownloadUtil не дописывает range query после проверки URL;
  Media3 Range/itag representation pinning сохраняются.
- Ограниченная DownloadTransferMetrics отделяет первый байт/байты от закрытия
  потока, не заявляет completion по close и не удерживает failed sources.
- Bulk addition читает полный source, добавляет по 50 вхождений (выбор приложения,
  не объявленный сервером лимит), проверяет STATUS_SUCCEEDED и setVideoId,
  сохраняет ACK progress перед следующим запросом. Readback ограничен,
  неоднозначный POST не должен повторяться.
- Новый `PlaylistTargetOperations.kt` и изменения SyncUtils/PlaylistSync должны
  разделить ownership normal sync/add/readback и сохранить local-only вхождения.
  На снимке D0 итогового прогона не было; свежий B2 GREEN записан ниже.
- На снимке D0 новый mutationClient в InnerTube отделён от reads: no replay/redirect,
  one-shot body, пересоздание обоих clients при proxy change. Socket regression
  тогда ещё не прошёл; свежий B1 GREEN и его пределы записаны в журнале ниже.

## 5. Общий gate и формат записи пункта

Для каждого пункта ниже: выбрать один → свежий осмотр указанных файлов → записать
точный baseline и регрессию → исправить только корень → выполнить целевой GREEN →
проверить границы/данные/отмену/performance → review → обновить Issue и этот план.
Команды выполнять из фактического worktree, с JDK/SDK из CUSTOM_BUILD.
Не начинать эти команды в DOCS_ONLY.

Обязательный результат: нет известных P0/P1 дефектов области, все перечисленные
критерии выполнены, ошибки/отмена завершаются, сохранение данных доказано.
Фиксировать PASS/FAIL/SKIP отдельно. Для отката — только свои изменённые файлы/
проверенный предыдущий APK; никогда потеря новых пользовательских данных.

Шаблон обновления внутри этого файла:

```text
Дата; ID; статус; checkout/branch; source commit + dirty/patch hash
Симптом и доказанный корень; изменённые файлы/решение
Проверка: точная команда или phone test ID; PASS/FAIL/SKIP; безопасное свидетельство
Производительность: условия, baseline/candidate, измерения и пределы вывода
Сохранение данных/откат; Issue/PR/artifact; оставшийся blocker
Следующий конкретный шаг; выполненные обязательные критерии [x] / оставшиеся [ ]
```

### B1. Запрет неявного повтора remote mutations

**Цель:** уже полученная сервером запись не повторяется движком при lost response,
408/503/redirect; reads сохраняют прежнюю рабочую авторизацию/proxy/lifecycle.
**Границы:** `innertube/src/main/java/com/zionhuang/innertube/InnerTube.kt`,
`YouTube.kt`, tests `MutationTransportTest.kt`, `PlaylistEditResponseTest.kt`.
**Контракт:** callers получают однозначный ACK или ошибку/неопределённость;
unknown outcome ведёт к readback B4, не к автоматическому повтору бизнес-записи.

- [x] Сверить последний no-replay patch с socket fixture и реальным списком write
  endpoints: playlist edit/create/delete, like/removeLike, subscribe/unsubscribe;
  отдельно классифицировать другие side effects, не обещать весь HTTP exactly-once.
- [x] Запустить `.\gradlew.bat :innertube:test --tests '*MutationTransportTest'`.
  Все 4 cases PASS: локальный сервер увидел ровно 1 mutation, включая тёплое reused
  соединение. Если fixtures не проверяют настоящий production client, исправить это.
- [x] Проверить no replay также на уровне body/engine/redirects; auth headers,
  proxy смена, закрытие обоих clients и отмена не регрессировали. Read endpoints
  продолжают пользоваться предназначенным read client.
- [x] Запустить `.\gradlew.bat :innertube:test`; отмечать live skips
  честно; выполнить targeted security/correctness review запроса/redirect credentials.
- [x] Записать GREEN на фактическом патче, reviewer результат и Issue #17.
  При FAIL B1 остаётся текущим. Не увеличивать timeout вместо устранения replay.

### B2. Общее владение целью при sync и добавлении

**Цель:** старая normal sync не стирает свежий ACK add, retarget/convert не пишет
в чужую цель, локальные вхождения и повторы сохраняются.
**Файлы:** `app/src/main/java/com/dd3boh/outertune/utils/PlaylistTargetOperations.kt`,
`SyncUtils.kt`, `PlaylistSync.kt`; `ui/dialog/ConfirmedPlaylistAddition.kt`,
`AddToPlaylistDialog.kt`; `PlaylistSyncTest.kt`, `ConfirmedPlaylistAdditionTest.kt`,
`PlaylistAdditionPersistenceTest.kt` в соответствующих test packages.
**Контракт:** единый key по настоящему target ID; fetch→apply и add→ACK→readback
принадлежат одному владельцу; освобождение при cancellation/error, без вечного lock.

- [x] Проверить current registry и всех callers: normalization `VL`/browseId,
  normal sync, UI add, readback; нет второго независимого mutex для той же цели.
- [x] Запустить `.\gradlew.bat :app:testStableCoreDebugUnitTest --tests '*PlaylistSyncTest' --tests '*ConfirmedPlaylistAdditionTest' --tests '*PlaylistAdditionPersistenceTest'`.
  В частности PASS: `pausedOldNormalFetchCannotEraseLaterAcknowledgedAddition`,
  `normalFetchWaitsUntilAdditionAndReadbackReleaseTheTarget`,
  `normalReplacementPreservesLocalDuplicateOccurrences`,
  `normalReplacementRefusesRetargetedOrConvertedPlaylist`.
- [x] Проверить transaction rollback, отсутствие false success до commit,
  освобождение registry/refs после error/cancel, отсутствие lock-order deadlock,
  возможность независимых целей работать без общей блокировки.
- [x] Review свежего diff и повтор нужной выборки после исправления замечаний;
  доказательства и Issue #17 обновить. Только затем B2 DONE.

### B3. Медленные/падающие загрузки и аудит всей сети

**Цель:** убрать доказанные лишние ожидания и ошибки stream preparation/transfer,
получить измеренный выигрыш без потери auth/cache/cancel; полный download действительно
завершается или возвращает ограниченную по времени понятную ошибку.
**Границы:** `utils/YTPlayerUtils.kt`, `WebPlayerPreparation.kt`, `utils/cipher/*`,
`utils/potoken/*`, `utils/NetworkConnectivityObserver.kt`, `playback/DownloadUtil.kt`,
`DownloadTransferMetrics.kt`, download manager/cache, Innertube clients;
lyrics/artwork/update clients инспектировать в составе карты сети, без массовой переписки.

#### Карта фактических сетевых путей (локальный осмотр 2026-10-13)

Версии кандидата: Ktor 3.5.0, OkHttp 5.3.2, Media3 1.8.0, NewPipeExtractor
v0.26.3, coroutines 1.10.2. Таблица описывает исходники этого worktree;
сетевые свойства телефона не измерялись. «Default» означает отсутствие явного
проектного переопределения, а не подтверждённый runtime timeout на устройстве.

| Клиент / операции и callers | Lifecycle / proxy / auth | Budget / retry / cancel | Cache / concurrency / результат осмотра |
| --- | --- | --- | --- |
| InnerTube reads: player/browse/search/next/queue/account; YouTube, SyncUtils, YTPlayerUtils | Два long-lived clients; proxy setter закрывает/пересоздаёт; общий ytClient, account/visitor context | 30s полный Call; engine read retries default, POST read redirect Ktor не следует; coroutine cancel до engine | Общего response cache нет; caller-owned pagination. Cookie/Authorization разрешены только HTTPS music.youtube.com:443 |
| InnerTube 13 writes: like/subscription/playlist edit/create/delete | Отдельный mutationClient, те же auth/proxy; ACK parser для add | 30s Call; no replay/redirect, one-shot body; cancel без повторной записи | Socket single-send и failure outcome; B1 GREEN. Exactly-once сервису не обещается |
| Playback tracking GET: YouTube.registerPlayback → InnerTube | History side effect; s.youtube.com нормализуется в music.youtube.com; origin проверен до отправки | 30s Call, read retry semantics; не B1 mutation guarantee | Не кешируется; новый loopback RED→GREEN исключает исходный чужой origin; каждый redirect hop очищает credentials |
| Subtitle GET / sw.js_data: YouTube, account visitor initialization | Read client; arbitrary subtitle origin не получает account headers | 30s Call; read retry/cancel | Parser/caller cache, не executable config; authenticated API не перенесён на иной host |
| NewPipe STS / decipher: YTPlayerUtils | Managed downloader; proxy при init; suspend IO bridge с owner scope | 30s Call и 30s extraction; owner cancel закрывает Call, response.use; native retry upstream, без business writes | Player-manager cache upstream. Два loopback RED→GREEN; ThreadLocal owner restored; CPU/monitor upstream не preempted жёстко |
| PlayerJsFetcher: embed hash + base.js, SignatureCipherManager/STS fallback | Один OkHttp; snapshot proxy, без cookies/auth | 30s Call; owned awaitResponse/body close/cancel | Один hash/code кеш + Mutex, explicit refresh при failure; matching bundled STS. Возможная правдоподобная stale config после rotation остаётся гипотезой |
| CipherWebView / SignatureCipherManager | Один owned backend под Mutex, destroy failed/cancelled; pinned bundled configs | load/transform 10s; один controlled reset/refetch; stale callback не завершает новый owner | Bundled configs/provenance сохранены; n-transform fail-closed. Runtime remote executable config не добавлена |
| PoTokenWebView / Coordinator / Generator | Backend session по visitor, expiry, failed-session retirement; proxy snapshot; без user Cookie | Optional whole 30s; HTTP30s; owned pending requests и cleanup; один retry backend | Streaming token per session, player token per request; WebPlayerPreparation per resolution memo, visitor rechecked after await |
| YTPlayerUtils URL validation / resolution | Один HTTP probe client, snapshot proxy; stream client headers без Cookie/Authorization | HTTP phase defaults; awaitResponse cancellable; resolution90s включает retries/preparation; 3 attempts с250/500ms backoff | Tiny Range probe не полный transfer. Plain URL без n bypass; memo null/positive; measured local fixture6→2 stages, no live Mbps |
| Media3 DownloadUtil / MusicService CDN/cache | Managed factories/service; proxy snapshot; headers конкретного representation | Phase defaults; retries Media3 + fresh URL invalidation after rejection; owner Media3 cancel/close | HTTP Range/DataSpec/itag pinned; URL lifetime safety margin60s; parallel downloads1–3 owner setting. Transfer metrics weak-key,5s reporting, close не completion |
| DownloadManagerOt URL overload | Синхронный legacy downloader; production URL caller не найден | Default HTTP; новый timeout/cancel не заявлен | Production migration вызывает byte-array overload; независимая legacy path вне текущего дефекта |
| LRCLIB / BetterLyrics / SimpMusic / KuGou: LyricsHelper/providers | Lazy/singleton Ktor clients, engine auto-selection; own YouTube auth не передаётся, proxy не задан | Caller provider8s, preferred3s, whole12s; только transient preferred retry≤2, cancel probes callers | Lyrics DB + bounded manual LRU3; ≤числа enabled providers, bounded outcome count даже при Channel.UNLIMITED; отдельные HTTP modules не переписывались |
| Coil remote artwork / local artwork | App ImageLoader, requests tied to caller; default network component, own account Cookie не задан | Library defaults и request disposal; runtime path отдельно не измерен | Memory30%, disk configured≤512MB, local path keyer; source review, без claims о сети телефона |
| Update / import URL | В текущем source найдены update preference/UI markers, отдельный HTTP updater не найден; remote playlist import использует YouTube browse/continuations | Общие Innertube/caller budgets, guarded complete source | Не придуман новый updater/client; произвольный remote executable downloader не добавлен |

Оставшиеся низкоприоритетные существующие вопросы lifetime/settings:
StreamUrlCache/rejectedClients и representation monitors не имеют eviction cap;
удалять monitors без модели ownership нельзя. Proxy preference применяется при
App.onCreate, hot-change settings contract отдельно не реализован. Логи текущего
YTPlayerUtils обезличены; broader lyrics diagnostics требуют отдельного review.
Эти вопросы не объявлены причиной медленного скачивания и не скрывают device gate.

- [x] Составить в этом разделе таблицу реальных clients/endpoints с timeout/retry/
  proxy/auth/cancel/cache/concurrency и измерениями; начать с current regressions.
  После pinned cipher ротации проверить свежий production parser и matching STS.
- [x] Целевой GREEN: StreamUrlResolution, WebPlayerPreparation, bundled cipher,
  CipherWebView lifecycle/script, OwnedHttpCallCancellation, PlayerCipherTimestamp,
  StreamCipherFallback, NetworkConnectivityObserver, PoToken и cache representation
  tests. Например `.\gradlew.bat :app:testStableCoreDebugUnitTest --tests '*StreamUrlResolutionTest' --tests '*WebPlayerPreparationTest' --tests '*Cipher*Test' --tests '*OwnedHttpCallCancellationTest' --tests '*PlayerCipherTimestampTest' --tests '*StreamCipherFallbackTest' --tests '*NetworkConnectivityObserverTest' --tests '*PoToken*Test' --tests '*PinnedStreamFormatTest' --tests '*CachedStreamRepresentationTest'`.
  Проверить фактический список матчей, отсутствующий suite не выдавать за PASS.
- [x] До performance fix определить сопоставимый baseline и критерий выигрыша:
  resolution time, first byte, total bytes/time, число retries, failures и UI
  отзывчивость при одинаковых quality/route/cache/parallelism. Несколько запусков,
  холодный/тёплый режим, report median/tail; не обещать универсальный Mbps.
- [x] После явного возобновления телефона: установлен точный Preview,
  full download нескольких разных доступных tracks, cancellation/resume/restart,
  ≥ полного файла, offline playback, CDN 403/rotation route и proxy/VPN;
  сверить что Stable данные и очередь остались прежними. Не менять radios без нужды.
- [x] Реальный403 на текущем release: rejected IOS URL invalidated, свежий
  VISIONOS/itag251 и точный full download без rejected-URL loop. Native WebView
  controlled rotation/fail-closed2PASS; неизвестные будущие players не гарантируются.
- [x] Review findings/RED→GREEN и измерения записаны; финальная сверка source/
  artifacts/данных PASS. Подробная B3 acceptance и границы — итог20октября.
  Issue #16 остаётся OPEN до integration/delivery B6, не из-за незавершённой B3.

### B3R. Актуальная скорость сети, самый первый пункт21октября

**Новый симптом:** загрузки завершаются, но владелец снова видит низкую скорость.
Старые71× доказаны только для одного маршрута/формата в Preview и не закрывают
это сообщение. Первая гипотеза — обычная Stable до сих пор без принятой B3;
это проверено installed hash: был4e8a6435…без B3, заменён signed1b294cd0….
Все6full current-route transfers успешны; новый matched old-Stable A/B не проводился.

- [x] Fresh phone package/APK hash/quality/parallelism и native backups; никакого
  clear/restore/uninstall Stable, VPN/маршрут не переключать ради красивого числа.
- [x] Разобрать failure run39484840033; отличить infra/dependency/test failure.
  Не запускать полный CI повторно без причины. S0 подпись только прежним key,
  source/package/version/cert/alignment/hash и post-update all-table/settings gate.
- [x] Один адресный Astra analysis, минимальный поддерживаемый effort; только
  unresolved speed chain, без повторного whole-repo audit/агентов на каждый шаг.
- [x] Сопоставимые cold-process/warm/full cases на правильном APK: resolution/first byte/
  тело/total, actual bytes/retries, codec/itag/route/cache, несколько разных controls.
  Не называть0bytes, tail-only либо cache hit полной скоростью. Не менять
  Range/retries/auth/quality/concurrency по догадке, сохранять incomplete-file guard.
- [x] Delivery gap устранён установкой уже принятой B3; нового production сетевого
  дефекта в этом прогоне не установлено, speculative rewrite не сделан.
  Прежние offline/partial/cancel guards сохранены; текущие bytes/data проверены.
  Ограничения записаны: не обещать «окончательно для всех будущих CDN».

### B4. Полное добавление в synchronized playlist без зависания/потерь

**Цель:** выбранный source целиком читается и переносится в правильную owned target,
ACK изменения переживают перезапуск; progress/cancel работают, ошибки видимы.
**Границы:** B2 dialog/helper/sync, `OnlinePlaylistViewModel.kt`,
`innertube/.../YouTube.kt`, EditPlaylistBody/Response и их tests.
**Зависимости:** B1/B2 DONE; transport single-send и единое target ownership.

- [x] Локально проверить source/target ID, одинаковые имена, полные occurrences,
  current isEditable и newly-created empty Room target. Transfer guard отклоняет
  incomplete/blank/repeated source membership до metadata insert; повторные videoId
  с разными setVideoId сохраняются. Реальная server readiness ещё не доказана.
- [x] Покрыть101mixed occurrences,51across-page occurrences, malformed ACK,
  partial success, real socket lost response/400/409 без replay, cancel между
  batches, normal sync race и forced Room transaction failure.
- [x] Production ACK batch commit до следующего POST, strict ordered ACK identities,
  bounded final/uncertain readback30s, сохранение local-only memberships и
  подтверждённых порций. Без удалённого rollback и без слепого replay.
- [x] Helper/Room/wire/continuation suites и полный3variant matrix GREEN.
  VM не принимает incomplete/selfloop/consumed token; Mutex сериализует fetch.
  Deterministic blocked-HTTP regression доказывает один запрос одной страницы.
  UI production wiring/compile проверены; rendered interaction остаётся pending.
- [x] Независимый correctness/security review локальной delta, CHANGELOG/notes,
  PHONE_TEST_PLAN и source-bound evidence подготовлены. Aislop Kotlin unsupported,
  без CLI score/новых зависимостей; native tests/lint/compiler/manual review.
- [ ] При доступном телефоне и разрешённой account записи — fresh backup в Preview,
  owned disposable target, новый synchronized playlist, полный source, реальные
  повторы/dedupe semantics, перезапуск, progress/cancel и сохранение local members.
  Source/Stable не редактировать, реальные плейлисты ради теста не чистить.
- [ ] Device acceptance/Issue17по собственным критериям → B4 DONE.
  B3 завершена20октября; новый запрос разрешил B4 device/account после S0.
  Переход к B5/B6/F только после фактического закрытия предыдущих gates.

### B5. Локальный BETA поиск

**Цель:** воспроизвести текущий симптом и исправить доказанный корень; полный/частичный
scan не теряет старую библиотеку, исчезнувшее разрешение не оставляет infinite UI.
**Файлы:** `utils/scanners/LocalMediaScanner.kt`, `TagLibScanner.kt`,
`MetadataScanner.kt`, scanner path/tree/ownership/reconciliation helpers,
settings scanner permission state, соответствующие scanner tests.

- [ ] После разрешения устройства проверить правильный package/source, filters,
  roots, persisted grants, MediaStore visibility и counts. Различать новый файл
  и уже индексированный, BETA=MediaStore vs TagLib. Не считать нулевой new count FAIL.
- [ ] Новый RED только для установленного корня: permission/reselect, malformed root,
  unavailable provider, partial traversal, MediaStore metadata filter либо UI state;
  не вводить спекулятивный `is_music` фильтр/очистку базы без evidence.
- [ ] Проверить partial/cancel/empty scan, atomic reconciliation, local IDs/album
  relations/likes/order/queue, повтор после ошибки и ручной запуск после grant.
  Не переносить granted SAF права Stable в Preview.
- [ ] Целевые scanner/permission/database tests + реальные BETA и TagLib проверки
  в Preview по PHONE_TEST_PLAN; Issue #5 и backup integrity отмечены.
  Не закрывать B5, если новый пользовательский сценарий остался непроверенным.

### B7. Изменение параллельности во время уже работающей загрузки

Локально21октября: UI уже передаёт новый выбор прямо в существующий
DownloadUtil.setDownloadParallelism (cap1..3), manager setter вызывает syncTasks.
Новая регрессия использует настоящий встроенный Media3 DownloadManager,
DefaultDownloaderFactory, SimpleCache и finite production resolver; upstream
контролируемый in-memory, не реальная сеть.1→3→1→2→3 при активных телах PASS;
уменьшение сохраняет16KiB prefixes, повышение возобновляет с точного offset.
User stop reason1 сохраняет32KiB, native resume докачивает все4файла byte-exact;
COMPLETED index ровно4, overlapping transfers одного ID не было. Никакого
спекулятивного production rewrite. Full3variant matrix SUCCESS1m47s; локальные
факты не заменяют UI/settings persistence и реальные phone transitions.

- [ ] Проследить preference→владелец DownloadManager→active/queued jobs. Новое
  значение должно сразу применяться без перезапуска приложения/сервиса/batch.
- [ ] RED→GREEN для1→3,3→1,1→2,2→3 при активных телах: корректный cap, отсутствие
  двойных jobs/утечки permits/гонки counters, сохранение prefix и completed files.
  Уменьшение не удаляет прогресс и не создаёт false-ready; повторы не штормят.
- [ ] UI показывает фактическое новое значение и живой progress; restart сохраняет
  выбор. Реальные phone transitions, cancel/resume и offline integrity обязательны.

### B8. Shuffle не сбрасывается без явного действия пользователя

Локально21октября подтверждён независимый дефект: validateQueuePos при любой
некорректной позиции выключал shuffle и переписывал весь shuffledIndex. Временный
player INDEX_UNSET тоже мог потерять current occurrence.5model tests:4реальных RED;
минимальный фикс чинит только позицию, сохраняет mode/order, игнорирует невалидный
player index, пустая очередь безопасно возвращает null/INDEX_UNSET.
Добавлены3Room file-backed close/reopen/resumption проверки, включая repeat ID,
shuffle order/current occurrence и явное пользовательское выключение. Полная
3variant матрица GREEN; исходный Room harness main-thread access исправлен на IO,
не выдаётся за production RED. Private shuffle-red.xml/b8-b9-matrix-green.log.
Остальной аудит: явный unShuffle — единственный оставшийся setter false; initQueue
читает Room flag, setCurrQueue переносит его в Player, callback не toggles при равенстве.
System resumption/controller restore и async mutable persistence требуют дальнейшей
проверки, не объявлены исправленными. Reboot/process-death/notification gates открыты.

- [ ] Карта всех owners/setters: Compose/controller/Player/QueueBoard, Room order/
  shuffledIndex, service save/restore, смена очереди, process death/reboot/update.
  Разделить режим shuffle, сам переставленный порядок и current occurrence.
- [ ] Найти сбросы defaults/init/lifecycle/races до завершения restore. Сохранять
  последнее подтверждённое пользовательское состояние атомарно; init не затирает
  сохранённое. Явное отключение shuffle пользователем остаётся допустимым.
- [ ] RED→GREEN для close/reopen, task removal, service restart, force-stop, cold
  launch/reboot, нескольких очередей и повторных вхождений; repeatMode не смешивать
  с shuffle. Native data/order/current-position проверки и отсутствие потери очередей.
  Не обещать недоказанную сохранность ещё незафиксированной операции при потере питания.

### B9. Play/Pause анимируется, но воспроизведение не начинается

Локально21октября: IDLE с сохранённым playWhenReady=true раньше превращал Play
в playWhenReady=false без prepare. Regression RED подтвердил отсутствие prepare;
минимальный общий toggle теперь prepare+play=true для IDLE. Pause indicator
не показывает IDLE как playing.8tests×StableCore/PreviewCore/StableFull=24PASS,
0fail/error/skip; private play-pause-red.xml и play-pause-green-*.xml.
Теперь native phone3PASS на exact Preview0269333d…: UI из реального IDLE с
playWhenReady=true после reconnect, transient focus loss→resume и manual pause
во время focus loss без самозапуска. Фактическое продвижение позиции проверено.
Это не доказательство всех call/Bluetooth/controller/network/stress причин.
Локальный код не включён в подписанную пару sourceffd4fd2.

- [ ] Воспроизвести на exact APK: новый track и resume, online/offline, cold/warm,
  быстрые повторные нажатия, route/focus/service/controller состояние.
- [ ] Trace click→command→prepare→audio focus→Player state/first audio; отличить
  UI-only animation, неготовый/disconnected controller, silent error, stalled prepare.
  Только privacy-safe диагностические категории; не скрывать exception.
- [ ] RED→GREEN установленного корня; нажатие даёт реальный переход либо конечную
  понятную ошибку/retry, не бесконечную анимацию. Не чинить задержкой/пустым retry.

### B10. Автотексты и актуальный offline cache без лишних записей

Первый локальный подшаг: текущий force refresh всегда пишет даже идентичный текст,
а definitive absence может стереть хороший текст без preferred-failure marker.
Сначала RED→GREEN политики записи; automatic triggers ещё НЕ подключены. Встроенный
Room lyrics row уже используется при offline display; отдельный sidecar/cache owner
нужно установить до обещания «пересборки». Manual edits сохранять, включая edit
во время in-flight fetch. Включение частого auto refresh до этих guards запрещено.

Storage foundation21октября:4RED/8 затем10policy tests GREEN, включая изменение
timing/translation и сохранение preferred-failure cooldown. Здоровый идентичный raw
не пишет новую строку/lastCheckedAt, другой healthy provider с тем же raw тоже no-op.
Definitive absence не стирает положительный cache/ручной текст. Старые explicit/UI
fetch paths сохраняют metadata writes/backoff. Новый автоматический path22октября
отделяет attempt cooldown от payload и не пишет identical positive/failure metadata;
автоматические download/listening triggers пока НЕ включены.
Обнаружен второй корень: результат provider мог затереть edit/delete, сделанный
после старта fetch.2RED в5реальных Room tests; compare-and-set текущей immutable
строки и upsert теперь внутри Room transaction.5GREEN, trigger counter подтверждает
0SQLwrites для identical/absence/late edit/delete и1write для нового текста.
Весь lyrics targeted run77PASS,0fail/error/skip. Первый test harness имел non-void
Before и был исправлен до валидного2RED; это не production failure.
Независимый Sol scoped review B9/B8/B7/B10 delta: blockers/findings не обнаружены;
model/Room доказательства не выданы за service/reboot/stress/device acceptance.
Новый refreshAutomatically проверяет manual/selected/legacy positive rows до
provider request и использует тот же transactional compare-and-set при commit.
Auto download/listening triggers, offline acceptance и F7 batch button остаются
следующими подшагами B10. Shared retry согласован последующим offline slice ниже.

Локальный подшаг22октября: bounded AutomaticLyricsRefresh — максимум2song
resolutions и128active/queued/retained identities, без detached jobs. Совпавшие
download/listening identities дедуплицируются; ключ учитывает metadata, local path
и enabled-provider signature. Monotonic cooldown считается от завершения;
preferred failures15min/rate limit1h не требуют timestamp writes в lyrics row.
Cancellation освобождает entry/permit без ложной успешной попытки, исключения
пробрасываются с bounded backoff. Завершённые entries вытесняются, active/queued — нет.
Прежний fetchMutexes неограниченно удерживал все song IDs до смерти процесса;
LyricsFetchLocks теперь удерживает только active/waiting callers и освобождает
ключи после success/error/cancel. Все manual/current/prefetch/automatic paths
сохраняют общий per-song mutex, не получают независимые конфликтующие locks.
Room tests проверяют0SQLwrites для automatic identical fallback/recovery/absence/
failure,1write для нового текста и сохранение edit/delete во время запроса.
Этот новый код НЕ находится в установленной Preview0269333d…или Stable1b294cd0….
Тесты нового API сначала дали compile RED (API ещё отсутствовал), не выдавать это
за воспроизведённый runtime regression. Первый широкий filter '*lyrics*' развернулся
в folder betterlyrics под Windows; исправлен на fully-qualified package filter.
После первого подшага package93PASS. Расширенная frozen-source валидация завершена:
555tests×StableCoreDebug/PreviewCoreDebug/StableFullDebug=1665PASS,0fail/error/skip.
PreviewCoreRelease minified build SUCCESS6m9s, release lint0Error/Fatal,
339Warnings/3Hints. Frozen rerun SUCCESS1m14s включает новые tests во всех вариантах;
StableFull UP-TO-DATE после уже успешного прогона того же source.
Source HEADffd4fd2,16non-MD delta files/digest
0cd6d22e885bb3ef9049b5102f16c64984f0b5362b29f5b7e8edaf121a57093c.
Новая local Preview APK7e49c6eb3aed0bd0db3b05ce7d3f7b83948011d2e8f8921f9aa81b36ae900142:
оригинальная Preview подпись/package/version92/non-debug/non-testOnly,
16KiB alignment/CRC и minified B3 range/EOF guards PASS. НЕ установлена/не опубликована.
Private outertune-device-20261021-return3/offline-checkpoint-20261022.json и frozen-xml.

Следующий локальный порядок B10:
1. Bounded single-flight owner на media identity/provider configuration реализован;
   nonforced UI/current/prefetch/automatic дедуплицируются. Попытки/cooldown отдельно от сохранённого
   payload: одинаковый текст с failure marker не должен терять backoff или писать
   DB timestamp на каждом старте. Не отключать существующий preferred-provider retry.
2. Guard ручного/выбранного текста до запроса и compare-and-set перед commit реализован.
   Legacy positive row без remote metadata считать защищённой, не угадывать авторство.
3. Следующий implementation step: trigger по фактическим первым audio bytes download work,
   не QUEUED/COMPLETED; shared automatic/UI/prefetch cooldown уже согласован локально.
   Покрыть не только network, но и player-cache→download-cache: при cache hit HTTP
   listener не сработает. Cap changes/resume/chunks не создают новые запросы текста
   в той же работе; явная новая работа/process restart — отдельная ограниченная сессия.
4. Listening trigger на реальное начало новой песни/повтор, независимо от ShowLyrics;
   pause/resume/recomposition не порождают storm. Download trigger не ждёт lyrics
   перед audio first byte. Проверить интеграцию уже общего owner с новыми triggers.
5. Установить единый offline payload owner и доказать чтение без сети после изменения;
   только затем F7 batch UI с progress/cancel. Не изменять пользовательские .lrc молча.

Уточнённые границы следующего подшага по реальному source:
- DownloadManager оборачивает переданный upstreamFactory своим downloadCache.
  First-positive-read observer нужен вокруг resolving/playerCache boundary:
  он увидит network и player-cache→download-cache, но не создаст ложный старт
  для полностью готового outer downloadCache. HTTP-only listener недостаточен.
- Один owned work token должен переживать cap stop/resume и STATE_STOPPED;
  terminal/remove/new explicit work/process restart определяют новую сессию.
  Ни callback QUEUED/DOWNLOADING, ни исходный nonzero cached progress сами по себе
  не доказывают фактические новые audio bytes. Lookup/DB не блокируют read thread.
- Listening state снимать на Player application thread после aggregated events;
  actual isPlaying и новый media-item occurrence/repeat, не один mediaId и не
  onIsPlayingChanged в одиночку (между треками isPlaying может не измениться).
- Общий persisted offline payload уже lyrics Room row: PlayerConnection наблюдает
  database.lyrics в combine и парсит вне main; Lyrics.kt получает актуальный display
  StateFlow. Не добавлять вторую расходящуюся копию или молчаливую запись .lrc.
- Shared retry slice согласовал cooldown с UI/current/prefetch: automatic обходит
  fresh negative7day gate, но остаются scoped in-flight/cooldown limits. Explicit
  forceRefresh bypass не зависит от них. F7 batch нужны отдельные явные outcomes/
  progress: null/skip/Unit фонового API не считать успешной синхронизацией.

**Запрос:** для каждого скачиваемого трека искать текст именно при фактическом
начале его скачивания, не при предварительной постановке в очередь и не после
завершения. При начале прослушивания автоматически освежать текст любого трека,
в том числе скачанного, и его offline cache. Одинаковый текст оставлять как есть.

- [ ] Найти существующие providers/cache/lyrics editor и общий refresh owner.
  Download trigger связать с реальным началом audio transfer, один раз на owned
  work/session, не на каждый chunk/retry; не задерживать first byte запросом текста.
  Listening trigger работает без открытого Lyrics screen; дедупликация in-flight
  не даёт pause/resume/recomposition storm и конфликтов download/listening refresh.
- [ ] Сравнивать текст/синхронизацию/перевод в согласованном представлении. При
  равенстве — ноль лишних DB/cache writes и timestamp churn. При новом валидном
  результате — атомарно обновить display и offline cache; старый хороший текст
  не удалять при offline/timeout/пустом/неавторитетном результате.
- [ ] Сохранить manual edits/явный выбор источника, identity/version/language и
  timed lyrics. Bounded concurrency, cancellation/lifecycle и provider budgets;
  отсутствие опубликованного текста не выдавать за успешно скачанный текст.
- [ ] RED→GREEN download-start vs queued/completed, одинаковый/новый/пустой текст,
  offline/retry/cancel/race/restart; реальная offline доступность после скачивания.

### B6. Источник, приёмка и две Preview APK

**Цель:** вся завершённая серия B1–B5 из проверенного source; один Preview release
с двумя правильно подписанными Core APK, честными notes и сохранённым v92.
**Границы:** build/CI/signing verification, Issues #9/#12/#15, docs, source commit.
Публикация только после B6 gate; текущий локальный этап её не разрешает.

**Обязательное уточнение21октября:** в GitHub Preview release description два
отдельных раздела: «Проверено / работает стабильно в указанном охвате» и
«Нестабильно / требует проверки / известные ограничения». Для каждого спорного
пункта package/source/реальные проверки; TODO не выдавать за реализованное.
Один удачный route не превращать в универсальную гарантию скорости.

- [ ] Зафиксировать source commit из сохранённого diff; проверить отсутствие private
  файлов и secrets. Обновить Issues, CHANGELOG, README EN/RU, локализацию и notes.
- [ ] Запустить translation audit и `git diff --check`; нужный полный native matrix
  по CUSTOM_BUILD: оба Core unit suites и release lint, relevant Full test/build,
  independent final/security review. Не называть live SKIP passed.
- [ ] Собрать оба подписанных minified universal Core из одного source; проверить
  packages/codes/certs/alignment/hash и receipt. Нет третьего Full asset.
- [ ] Приёмка относится к этим исходникам/APK, а не старому scanner CI; подтвердить
  сохранение данных и обязательные phone/service случаи. При различии source
  после проверки определить и выполнить нужную повторную проверку.
- [ ] Если разрешение на Preview поставку актуально: обновить существующий prerelease,
  не создавать новую ревизию/Stable promotion; release description source commit,
  обе identities/hashes, что проверено/не проверено. Remote assets сверить по digest.
- [ ] При FAIL не публиковать неготовый pair, оставить предыдущие проверенные private
  APK/receipt для rollback без удаления пользовательских данных. Закрывать Issues
  только по их собственным критериям, не автоматически все v92 задачи.

## 6. Следующие функции: спецификация и безопасная последовательность

До B1–B6 DONE к этим пунктам не переходить. Если реальный backend/схема не позволяют
часть требования, сначала предъявить конкретное ограничение владельцу; не
подменять функцию незаметным упрощением или обещанием полноты без данных.

### F1. Клонировать YouTube Music playlist в новый собственный

**Ожидается:** явное действие «создать копию», имя новой цели и выбор Local либо
Synchronized. Получается новый owned playlist, исходник не изменяется. Сохраняются
порядок и повторные вхождения; рекомендации не копируются. Local playlist может
содержать remote песни: это не автоматическое скачивание аудио.
**Области:** `ui/menu/YouTubePlaylistMenu.kt`, `OnlinePlaylistScreen.kt`/ViewModel,
существующий add coordinator, playlist DB/entities, Innertube create/edit, locales.
Новые классы/schema добавлять только после проверки имеющихся create/import механизмов.

- [ ] Исследовать существующий create/copy path и полный parser; определить contract
  source snapshot complete, новый target ID, ordered occurrences, unavailable rows.
  Недоступные позиции показывать явно; не обещать полного клона после тихого пропуска.
- [ ] RED для local: >page tracks, duplicate occurrences, same source/target name,
  cancellation/transaction failure/incomplete source; source unchanged.
- [ ] Local create+members одной атомарной операцией; UI success только после commit.
  Обход pagination по порциям, network/DB вне main, без N+1 metadata requests.
- [ ] Synced: owned target creation с явными выбранными параметрами (без молчаливой
  публичности), затем B1/B2/B4 batch/ACK/readback path. Не повторять неоднозначный
  create: обнаружить уже созданную цель или показать uncertainty до новой операции.
  При частичной серверной записи сохранить цель/progress, не удалять её автоматически.
- [ ] Проверить оба режима, UI progress/cancel, offline local reopening,
  аккаунт/proxy/error, large playlist memory/latency, order/duplicates и перезапуск.
  Translations всех locales, Issue, tests, phone acceptance и docs → F1 DONE.

### F2. Все доступные треки исполнителя, включая совместные

**Ожидается:** отдельная вкладка на странице исполнителя с доступными песнями,
альбомными/single tracks, гостевыми участиями и collaborations. Цель — охват всех
доступных сервисом песен с доказанной атрибуцией исполнителю, не только top songs.
**Области:** `ui/screens/artist/ArtistScreen.kt`, `ArtistSongsScreen.kt`,
`ArtistItemsScreen.kt`, Artist/ArtistItems ViewModels, `innertube/pages/Artist*.kt`,
YouTube browse/search/parser, artist-song relations если действительно нужны.

- [ ] До UI проверить capabilities endpoints/continuations/catalog, авторитетные
  artist IDs/credits и ограничения account/region. Одно совпадение имени не
  доказывает участие. Если backend скрывает credits/catalog, показать предел полноты,
  а не надпись «все» для обрезанных top songs; решение согласовать при реальном конфликте.
- [ ] RED fixtures для albums/singles/collaborations/feat с artist ID, alias,
  namesake nonmember, pagination loop/error, одинаковой песни из нескольких release,
  разных live/remix/clean versions. Дедупликация display по доказанной идентичности,
  версии не склеивать по одному title.
- [ ] Загрузка вкладки по запросу, bounded background pagination, общий keyed cache
  и cancellation при смене artist; incremental list со stable IDs, видимым progress,
  partial result/error/retry. Срок и account/region invalidation кеша явные.
- [ ] Проверить completeness available pages, features inclusion, no false members,
  scroll/render/rotation/exit, доступность и locales, memory/request count, phone UI.
  Issue и доказанный охват записаны; неполный endpoint не выдаётся за полный каталог.

### F3. Поиск дублирующихся треков

**Ожидается:** сначала безопасный просмотр групп кандидатов и причины совпадения.
Никакого автоматического удаления файла/песни/playlist occurrence или merge данных.
**Области:** library queries/entities/DAO, local file/SAF identity, будущий UI в
library. Сначала найти имеющийся duplicate helper и его смысл; новый generic framework
или миграция не нужны, пока нет конкретного требования хранения.

- [ ] Разделить точные identity matches (remote videoId, canonical local identity;
  отдельные playlist occurrences допустимы) и похожие recordings (title/artist/
  duration/album/version). Local-vs-remote match — кандидат, не доказанная копия.
- [ ] RED: одинаковые titles разных artists, featured artists, live/remix/acoustic/
  clean/slowed versions, duration tolerance boundary, inaccessible SAF, одинаковое
  содержимое разных файлов, intentionally repeated playlist rows.
- [ ] Индексированное группирование O(n) / O(n log n) вместо всех пар O(n²).
  Optional content hashing потоково и только для выбранных candidates; bounded IO,
  кеш по file identity+size+modification, cancellation между порциями, audio вне RAM.
  Если provider не даёт надёжный modification ID, не доверять старому hash без проверки.
- [ ] UI объясняет причину/confidence и различает track identity/version/occurrence;
  action delete/merge не входит в эту задачу и требует отдельного safety design.
- [ ] Проверить read-only invariance библиотеки/файлов, false positives, большой
  fixture, измерения latency/memory и cancel; locales/Issue/phone UI → F3 DONE.

### F4. Максимальное качество скачиваемых файлов и гибридное сохранение

**Запрос владельца2026-10-15:** только для скачиваемых треков: достаточно высокий
исходный битрейт (ориентир≥256кбит/с, точный порог определить позже) сохранять;
для более низкого рассмотреть конвертацию в файл с большим итоговым битрейтом.
Онлайн-воспроизведение оставлять в исходном формате ради производительности.
**Приоритет:** сейчас НЕ реализовывать и не подключать encoder/dependencies;
вначале закрыть B1–B6, особенно сеть/загрузки/отзывчивость/ошибки. Затем F backlog.

**Техническая граница:** большее число кбит/с после lossy→lossy не восстанавливает
утраченные детали и не даёт гарантии улучшения/отсутствия дополнительных потерь.
Битрейты разных кодеков не равны качеству. Оригинал сохранять; не выдавать
увеличение размера или metadata за доказанное улучшение. Порог256 пока пожелание,
не обещание доступности такого исходника каждому треку/аккаунту.

- [ ] При старте F4 исследовать реально доступные source formats/битрейты/codec,
  ограничения аккаунта и существующий encoder runtime в Core/Full. Сначала выбирать
  лучший пригодный исходник, затем определять необходимость отдельного экспорта.
- [ ] Уточнить формат результата/порог по codec и критерий пользы. Для высокого
  source сохранить payload без повторного lossy encode; для низкого хранить
  оригинал и предусмотреть отдельный экспорт только с честным описанием результата.
- [ ] До реализации определить bounded CPU/память/батарею, очередь/отмену,
  атомарную запись/проверку полного файла и metadata/playlist consistency.
  Не менять старые файлы/кеш автоматически и не ставить ложный ready до проверки.
- [ ] RED→GREEN: граничные bitrate/unknown codec/ошибки encoder/cancel/storage,
  длительность/channel/sample-rate consistency и сохранность оригинала;
  онлайн path/latency/representation/cache не изменились.
- [ ] Контрольное прослушивание/сопоставление с source и объективные параметры;
  не принимать эффект одного увеличенного bitrate за качество. Device acceptance,
  лицензии/buildability двух Core packages и честные notes обязательны.

### F5. Понятное недоступное действие для уже загруженного трека

**Запрос20октября:** в параметрах/опциях скачанного трека значок загрузки остаётся
видимым, действие не нажимается, подпись строго «Трек загружен» (с локализацией).
Не скрывать action и не превращать его в повторную загрузку. Приоритет после B6.

Offline source map22октября: общие overloads находятся в ui/menu/GridMenu.kt,
а не отдельном DownloadGridMenu.kt. Completed сейчас заменяется action удаления;
single-song callers — SongMenu, PlayerMenu, YouTubeSongMenu. Здесь нужен отдельный
disabled download action, сохранив доступное удаление; нельзя вслепую поменять общий
bulk helper для Album/Playlist/Selection. DownloadUtil.isDownloadCompleted уже
существует: проверить его фактический cache/index contract до нового helper.

- [ ] Найти все относящиеся song menus/параметры и общий ready state/helper;
  переиспользовать проверку фактического файла, а не один исторический DB flag.
- [ ] RED→GREEN states: ready→disabled label/icon; missing/unreadable/stale-index→
  enabled «Загрузить»; queued/active→существующая cancel/progress semantics.
- [ ] Не менять bulk/удаление/offline identity автоматически; семантика
  accessibility disabled, dark/light contrast, locales и реальная phone UI проверка.

### F6. Импорт треков — обратный путь существующего экспорта

**Запрос20октября:** экспорт уже сделан; обеспечить понятный работающий импорт.
Исходники уже содержат LibraryTransferHost/import preview и menu в LibrarySongsScreen;
не создавать второй importer по одному предположению, что первый отсутствует.
Рабочее толкование исполнителя: обратный импорт формата существующего экспорта;
это не обещание, что metadata archive содержит сами audio files.

Offline source map22октября: transfer/TransferRepository.prepareImport → staging/
preview → commitImport повторно проверяет local access и inventory внутри transaction.
UI entry/SAF owned by ui/dialog/LibraryTransferHost; codecs JSON/CSV/M3U и лимиты
8MiB/10000tracks уже есть. Начинать с TransferRepositoryTest/TransferCodecTest/
LibraryTransferHostTest и собственного export→preview→commit round-trip, не со
второго parser/importer. Уже принятые native imports1new+2new не доказывают полный
round-trip всех форматов, local permissions, повторы или cancel/error gates.

- [ ] Проверить доступность import entry на установленной Stable/Preview, export
  formats и реальный round-trip. Различить отсутствующий UI, отказ parser и
  неподдерживаемый audio import; при существенной неоднозначности уточнить до кода.
- [ ] Переиспользовать текущий parser/preview/atomic commit; добавить недостающий
  путь или исправить доказанную ошибку. До подтверждения показать new/existing/
  duplicate/unresolved/invalid counts; неизвестные local paths не считать готовым аудио.
- [ ] RED→GREEN: свой export→import, повторный import без потери/дубликатов,
  порядок/повторы/likes/local-vs-remote, malformed/oversized/cancel/provider error.
  Не заменять библиотеку backup restore и не редактировать remote playlists без
  отдельного бизнес-действия; original files/данные сохранять.
- [ ] Native round-trip на отдельном fixture, fresh backup/integrity, locales/
  accessibility/видимый результат. Только затем F6 DONE.

### F7. Кнопка синхронизации текстов всех скачанных треков

В Settings→Lyrics добавить явное действие на общем refresh B10: пройти только
фактически доступные скачанные tracks, актуализировать тексты и пересобрать их
offline cache. Progress/current/updated/unchanged/unavailable/error counts, cancel,
bounded IO/network, повтор без дублей и нулевые записи при одинаковом тексте.
Не очищать весь cache перед успешным получением замены. Проверить offline/restart,
частичный отказ/provider limit, accessibility/locales и сохранность manual edits.

### F8. Прямое добавление YouTube Music playlist в библиотеку

Проверить существующие bookmark/heart/add-to-library paths для чужого и своего
remote playlist. Нужен доступный понятный action без предварительного local clone,
не создание копии и не remote edit. Сохранить browseId/source identity, metadata,
порядок/пагинацию, duplicate/idempotence и restart/offline отображение. До нового
кода воспроизвести недоступный/скрытый action; проверить пустой/неполный/недоступный
source и не уничтожать прежний кеш. F1 clone остаётся отдельным действием.

### F9. Максимальная отказоустойчивость и оптимизация — САМЫЙ ПОСЛЕДНИЙ пункт

После всех предыдущих gates пройти весь проект по реальным process owners:
network/auth/mutations, playback/focus/controller, downloads/storage/cache,
scanner/import/export/DB/queue/sync, lyrics/artwork/update, UI/background lifecycle.
Составить risk map и измерения latency/CPU/RAM/IO/battery; выбирать доказанные
узкие места, не устраивать массовый rewrite/новые зависимости по предположению.
Каждое исправление: reproduce→RED→minimal fix→GREEN→regression/device acceptance,
backup/rollback и честные limits. Сохранность/отмена/понятная конечная ошибка и
security важнее синтетической скорости. Это конечный аудит, не повод отложить
проверки безопасности и регрессий в текущих задачах до самого конца.

## 7. Журнал и передача между чатами

### 2026-10-13 — D0: единые правила и план

Документы разделены на две обязательные основы (ENGINEERING, WORK_PLAN), короткий
автозагружаемый AGENTS и специализированные процедуры. Старые отчёты/планы помечены
архивом; авторство, лицензии и полезные свидетельства сохранены. Основной checkout
и активный worktree имеют одинаковые основы, но исходники остаются разными.
Последний no-replay/shared-target патч отмечен незавершённым; телефон и код на паузе.
Для этого запроса выполнены только проверки документации и сохранности изменений;
никаких новых обещаний GREEN, новой пары APK или принятого phone исправления.

Проверки D0: в каждой копии 27 project Markdown files, 0 отсутствующих локальных
ссылок; `git diff --check -- '*.md'` — PASS. Семь основных файлов совпадают
побайтно между checkout. Прежние non-Markdown working changes сохранены по SHA-256:
1 в основном checkout и 86 в рабочем кандидате; HEAD не изменён. Независимый
docs-only review после исправления Windows-команд и historical-release guard — PASS.
Новые документы и изменения пока локальные: commit/push/CI/publication не выполнялись.
Приватный rollback исходных Markdown сохранён вне репозитория.

Перед окончанием будущего чата обновить текущий пункт, последние выполненные
команды/артефакты, точный blocker и следующий шаг. В новом чате после обязательного
чтения не перезапускать закрытые проверки без причины, не брать устаревший архив
как очередь. Следующий технический шаг при разрешении кода — B1 socket GREEN на
реальном mutationClient, затем review и запись результата; не запускать всё сразу.

### 2026-10-13 — возобновление B1 (LOCAL_TECHNICAL)

Прямой запрос владельца выполнять NETWORK v92 передаёт локальную техническую
работу B1 → B2 → B3. F1–F3, телефон и публикация вне текущего этапа.
Подтверждён кандидат codex/fix-scanner-library-l10n, HEAD 2662e90275ab906864cf4af544a622535e44afb2
с dirty/untracked файлами. Приватный rollback сохранён и сверен: 110 файлов,
baseline manifest SHA-256 52def0dcc3b0c66263b57ed3c8eb9c5c8fedf832ca1dcba91e2c0f0e4882f436,
каталог вне Git: outertune-network-20261013-resume. B1: сначала production socket
regressions, затем Innertube suite и targeted review. Исторический RED сохранён.
Решение: используем существующий WORK_PLAN как ledger, без нового плана/массового
commit чужих dirty изменений; source-bound результаты фиксируем fingerprint.

### 2026-10-13 — B1 DONE, B2 ACTIVE

Кандидат/HEAD прежние; non-Markdown dirty manifest SHA-256:
5400375d7a9f517cb7100ff70d892d39cee69cc650acd87623296ea72d3b952d.
MutationTransportTest: 4 PASS, 0 FAIL,0 SKIP; warm lost-response/408/503/307
дают ровно один POST. Добавлено утверждение failure для каждого unacknowledged outcome.
Команды: .\gradlew.bat :innertube:test --tests '*MutationTransportTest';
затем :innertube:test (после усиления assertion тоже): 99 total,85 PASS,0 FAIL,14 live SKIP.
Свидетельства вне Git: outertune-network-20261013-resume/b1-socket.log, b1-final.log, b1-xml.
Независимый targeted security/correctness review: B1 blocker не найден; unfollowed
307 вызывает RedirectResponseException по установленному Ktor 3.5.0.
13 write entry points используют mutationClient; общий auth сохранён, proxy setter
закрывает/пересоздаёт оба клиента. Playback registration — telemetry side effect
на read client, вне B1 guarantee; это не глобальная exactly-once семантика.
Issue #17 обновлена, остаётся OPEN/device pending. Производительность здесь
не заявляется. Следующий шаг B2: helper/Room/sync regression suite и review.

### 2026-10-13 — B2 DONE, B3 ACTIVE

Кандидат/HEAD прежние, dirty manifest cb97c2c03232fda13dc348666d6c8df72a9d9d468ce6494154f868a8775a1010.
Команда: .\gradlew.bat :app:testStableCoreDebugUnitTest --tests '*PlaylistSyncTest' --tests '*ConfirmedPlaylistAdditionTest' --tests '*PlaylistAdditionPersistenceTest' --max-workers=2.
Первый GREEN 34/34; после усиления final readback/waiter cancel/error-release —
36 PASS,0 FAIL,0 SKIP (14 sync+16 helper+6 persistence). Evidence вне Git:
outertune-network-20261013-resume/b2-targeted.log, b2-final.log, b2-xml.
Независимый review production callers/registry/Room: blocker не найден.
Только tests усилены в этом шаге; existing production patch подтверждён.
Issue #17 обновлена и OPEN; B4 и phone acceptance не объявляются закрытыми.
Следующий шаг B3: fresh network selection, карта actual клиентов, локальные
измерения; исследовать read/tracking credential redirect риск, найденный review.

### 2026-10-13 — B3: подтверждённые RED и границы измерений

CredentialTransportTest:3 RED →3 GREEN на loopback; synthetic Cookie попадал
на чужой origin, tracking начинал внешний запрос. Network interceptor обоих
Innertube clients очищает Cookie/Authorization вне HTTPS music.youtube.com:443;
tracking валидируется до отправки. Read redirects сохранены.
NewPipeCancellationTest:2 RED →2 GREEN — cancel/timeout не могли остановить
body read до release локального сервера. Теперь extractor suspend/IO, owned Call
отменяется child watcher; response.use,30s request/stage budget. PlayerJsFetcher
получил30s call budget. Подготовка resolution получает90s общий budget, timeout
возвращает failure; отмена владельца пробрасывается. Это cooperative cancellation,
не гарантия принудительной остановки CPU/monitor в стороннем extractor.
Performance критерий до прогона:7 чередующихся пар,3 attempts,2 optional stage
по25ms, тот же суммарный750ms backoff. Baseline повторяет missing-preparation
на каждой попытке; candidate использует current memo. Запросы6→2, median
fixture ≤95% baseline; warm repeated memo accesses измеряются отдельно.
Никакого вывода о реальном CDN throughput/скорости телефона из fixture.

### 2026-10-13 — B3: full Core JVM GREEN

Source HEAD2662e90275ab906864cf4af544a622535e44afb2 + non-MD dirty manifest
d6a5530f199d504e8831ee7ef7477d216e04363fec1c02247ea9e6fc649ea317.
Команда: .\gradlew.bat :innertube:test :app:testStableCoreDebugUnitTest :app:testPreviewCoreDebugUnitTest --max-workers=2.
BUILD SUCCESSFUL 1m50s. Innertube104 total:90 PASS,0 FAIL,14 live SKIP;
Stable Core74 suites/438 PASS,0 FAIL,0 SKIP; Preview Core74 suites/438 PASS,0 FAIL,0 SKIP.
Evidence: outertune-network-20261013-resume/core-matrix.log и final-*-xml вне Git.
Targeted network/queue/cache selection также GREEN (b3-targeted.log); final matrix
включает её. WebPlayerPreparation13 PASS, включая budget RED→GREEN; terminal
собственный timeout = failure, caller cancellation отдельно escapes.
Первый7-pair fixture: median952.15→829.26ms, tail964.71→841.01ms, warm median0.013ms.
Повтор внутри full Stable suite: median908.48→802.58ms, tail911.82→806.08ms, warm0.008ms.
Это optional-source calls6→2 в synthetic fixture с25ms/stage и750ms backoff,
а не доказанное уменьшение реальных HTTP requests/Mbps. Порог5% median выполнен.
Независимый final B3 correctness/security integration review: blockers нет;
cooperative timeout не preemption CPU/Java monitors. Translation audit51 locales/580keys/0defects.
Release lint Core и Full/source-buildability проверки ещё выполняются; device PAUSED.

### 2026-10-13 — B3 WAITING_DEVICE: финал локальной работы

Source/HEAD/manifest прежние (d6a5530f199d504e8831ee7ef7477d216e04363fec1c02247ea9e6fc649ea317).
Release checks: .\gradlew.bat :app:lintStableCoreRelease :app:lintPreviewCoreRelease --max-workers=2:
PASS,3m28s,0errors; Stable340warnings+3hints,Preview338warnings+3hints.
Warning UseKtx в YTPlayerUtils относится к существующему Uri.parse пути; отдельной
механической переработки API ради стилистики нет. Полные lint reports сохранены build/reports.
.\gradlew.bat :app:testStableFullDebugUnitTest :app:assembleStableFullRelease --max-workers=2:
PASS,3m31s; Full438 PASS,0FAIL,0SKIP; R8 minified universal/ABI outputs присутствуют
в app/build/outputs/apk/stableFull/release. Это source-buildability проверка,
не принятый phone APK/третье публичное asset; signer/alignment не выдаются за проверенные.
Совокупность final matrix:1404 PASS,0FAIL,14 live SKIP (90Innertube+3×438app).
Compiler/Gradle deprecations и upstream Compose mapping warning сохранены в логе;
это не нулевой warning count. Aislop CLI: SKIP, Kotlin не поддерживается, без score;
ручной quality/correctness/security review и native checks выполнены.
Evidence вне Git: outertune-network-20261013-resume/core-lint.log, full-source-build.log,
final-stable-full-xml, original patched-files rollback и manifests. Прежние86dirty
non-MD originals:79 неизменны,7 изменены в рамках запроса; исходники отсутствующих
в dirty snapshot clean NewPipe сохранены из неизменённого HEAD и сверены Git blob783e4bb46d487b8f4259bf8a5c5566b06c2f6ca5.
Два новых loopback suites добавлены; никакого reset/clean/удаления/переноса dirty source в main.
HEAD и tag unchanged:2662e90275ab906864cf4af544a622535e44afb2 и f067bd08434b1c76d1725857e1436fe4a0d6a93c; version0.11.1/code92.
README EN/RU, CHANGELOG, release draft и текущие правила/план синхронизированы
между основной папкой и кандидатом только как документация. Issues#16/#17 обновлены
и OPEN. Commit/push/CI/new Core pair/publication не выполнялись.

Не проверено: реальный Android WebView/lifecycle, действующий player/CDN и аккаунт,
полный download/firstbyte/throughput/battery, cancel/resume/restart/offline, proxy/VPN,
сохранение live Stable данных на точном APK. Телефон не опрашивался, ADB не запускался.
После явного сообщения владельца о доступности: зафиксировать точные source/receipt,
подготовить подписанный Preview Core с прежней Preview identity, сохранить независимый
Preview backup и свежий обычный Stable export, проверить restore только в Preview;
выполнить P0-11/P0-12,P1-04..09,P2-05/06 и rotation/403 по PHONE_TEST_PLAN.
Критерии B3 не удалены: нет DONE до реальных phone tests. ACTIVE пунктов нет,
B4/B5/B6 и F1–F3 не начинались. Следующий шаг именно device acceptance B3.

Финальная документационная проверка:8 текущих entry/status Markdown,0 missing links; git diff --check PASS. Все8 файлов совпадают между checkout; финальный non-MD source manifest не изменился после matrix.

### 2026-10-14 — B3 device acceptance возобновлена

Прямой запрос владельца снимает phone pause; доступен один Android13 device,
Stable/Preview0.11.1/code92 установлены, updates12 октября (старый source).
Non-MD source manifest d6a5530f... вновь сверен: без изменений. Installed APK
сохранены приватно для rollback; базы/архивы/диагностика только вне Git.
План: exact signed Preview build/verify → независимый Preview backup и fresh
Stable export → restore только Preview → реальные download/offline/cancel/restart.
Stable library и общие external media не очищать; publication/новые функции не начинаются.

Exact Preview Core universal собран и установлен через update без очистки данных;
APK SHA256 e8c92b007071e96c5ff4db7536098ac1342ca90a8e760c6e5ba4943ae529192f,
sole signer 25f64fa07f67e341a5847286f7111d59f92d189255d0cf37b1283375f340bf63,
apksigner/16KiB zipalign/package/version PASS. Stable APK не обновлялся.
Оба native backup экспортированы и проверены ZIP CRC/SQLite quick_check/FK;
fresh Stable backup восстановлен только в Preview. Сверка учитывает song.db-wal:
2954 songs,3 playlists,1210 playlist occurrences,18 queues/3111 queue items;
все таблицы совпадают по row hash кроме song.dateDownload (511 отметок сброшены,
так как аудио не входит в backup). Иные поля song не изменились.
Приватные архивы, rollback APK, receipt и логи:
C:\Users\bage\.codex\tmp\outertune-phone-20261014 (вне Git).

Первая реальная одиночная download attempt не завершилась до ручной отмены;
cancel вернул действие «Загрузить», completed не заявлен. В release log отдельно
наблюдаются HTTP403 и cipher_config unknown_player/unknown_cached_player;
причинная связь с body403 ещё не доказана. Для определения фактического device
player hash добавлена безопасная диагностика public8hex hash к warning.
Это новая source delta: прежний full matrix относится к d6a5530f..., а не к
следующей diagnostic APK. Следующий шаг: проверить точный device hash и pinned
upstream config, regression RED→GREEN, новый Preview/реальный full transfer.

После восстановления рабочей сети владельцем device warning подтвердил player
21090930. Добавлена только его запись RG(5,5449,INPUT)/xa/STS20738 из
[pinned upstream936415767057b5ad74ad1591a2c4fea2c55d9321](https://github.com/ZemerTeam/zemer-cipher/blob/936415767057b5ad74ad1591a2c4fea2c55d9321/library/src/main/assets/player_configs.json)
(GPL-3.0; прежние entries сохранены). Bundled asset+production parser regression:
RED expected exact config but null → GREEN.16 targeted Preview tests,
439 full Stable Core tests и16 targeted Stable Full tests PASS,0failures/errors.
Независимый targeted review: blockers нет; mapping не доказывает работу CDN.
Config Preview APK4d38a27d08b5eadd9a107824c9acf7005620bb4c08a287ae633f13aa3b815816
verify/update PASS; source manifest eaeccf414611b4b7f7fb8a42326516cf3e5ba13af01a1025a2dada08c705243c.
Unknown-player warning пока не повторился, но полный download не завершён.
Для реального определения body/queue состояния сохранены в release только
обезличенные transfer counters и download-state flags. Следующая APK source
будет отличаться этой диагностикой; B3 ACTIVE, никаких phone PASS по целому файлу.

### 2026-10-14 — частичные phone результаты, новая пауза и локальный финал

Владелец вновь запретил работу с телефоном; после запроса ADB не выполнялся.
Последний установленный Preview Core APK:
1c2a1ba96b8883b2af2d29d17619a2d727d38ec14e8ece5f422f389248a81a32;
source manifest c133ad3e5a80704951c0633e2be9fcce874cfe0f8f799ceb65cc5bc76c1389a8.
Подпись/package/version/alignment/update PASS до паузы; Stable APK не обновлялся.

Два отдельных файла достигли DownloadManager COMPLETED:
bytes=contentLength=3433755 и4605080. HTTP body measurements:
13416ms/255944bytes/s и801ms/5749163bytes/s; request→first byte856ms и609ms.
Это не парный baseline и не универсальный прирост скорости. Недоступные library
items получили конечный UNPLAYABLE/REQUEST_ERROR с0bytes. Offline cold start и
middle seek первого файла шли без default network; после seek к концу позиция
вернулась к началу, совместимо с repeat. Отдельный EOS не зафиксирован.

Отмена повторного download файла2: STOPPED/stopReason1,committed114688bytes;
при последующем ручном resume после restart использовано122880/4605080bytes.
Последний snapshot DOWNLOADING, итог COMPLETED до паузы не снят. Flags airplane,
Wi-Fi и mobile data были восстановлены к исходным до новой паузы.

Fresh локальная проверка точного source: Stable Core439 PASS, Preview Core439 PASS,
Full download/cipher selection61 PASS — всего939,0failures/errors/skips.
Оба Core release lint PASS,0errors; прежние340/338warnings+3hints. Финальная
сверка всех89non-MD source files и APK hash PASS. Два targeted independent review:
blockers нет. Aislop Kotlin не поддерживает; использованы native compiler/tests/lint
и ручной review, без выдуманного CLI score.

[Подробный ledger](V92_NETWORK_PHONE_2026-10-14.md) разделяет подтверждённые
transfer/partial/offline snapshots и отсутствующее доказательство. Issue #16
обновлена и OPEN/needs-device-check. B3 WAITING_DEVICE; B4–B6/F1–F3, commit/push,
новая версия/tag и публикация не начинались.
Первый шаг после явной доступности: снять итог текущего resume, подтвердить полный
файл2 офлайн/EOS и сохранность первого; затем P0-12/P1-04..09/P2-05/06,
сопоставимые cold/warm/route cases и fresh Stable data/queue comparison.

### 2026-10-15 — продолжение в том же чате, источник повторно сверен

Запрос «Продолжай тут» сохраняет ранее установленную паузу телефона. ADB и другие
device действия не выполнялись. Сверены worktrees/branch/HEAD и весь набор dirty
non-MD sources: те же89files, нет добавленных/пропавших, все hashes совпали с
c133ad3e5a80704951c0633e2be9fcce874cfe0f8f799ceb65cc5bc76c1389a8.
Локальный APK совпал с receipt1c2a1ba96b8883b2af2d29d17619a2d727d38ec14e8ece5f422f389248a81a32.
Исторический tag по-прежнему f067bd08434b1c76d1725857e1436fe4a0d6a93c;
пять входных/status документов совпали между checkout.115dirty/untracked entries
сохранены.939tests и lint14октября заново не запускались: source не изменился.

Доступная локальная часть B3 завершена; новый независимо доказанный дефект не найден.
B3 остаётся WAITING_DEVICE. Запрошено уточнение доступности телефона; до явного
ответа продолжение device acceptance запрещено. Следующий шаг после разрешения —
точный установленный Preview/итог resume/полный offline файл2/EOS, как в handoff.

### 2026-10-15 — B3 ACTIVE: телефон снова явно разрешён, обнаружен mixed queue UI blocker

Владелец: «Телефон доступен, продолжай приёмку B3». Точный установленный Preview
APK hash совпал с1c2a1ba…a81a32; повторная установка не требовалась. Два свежих
штатных backup с WAL прошли quick_check/FK. Файл2 после прошлого resume имеет
completed marker; cold offline start/seek middle/seek near end и EOS подтверждены:
PlaybackState3 →1 на position281530ms, buffered281521ms, error=null, default network
none. Повтор очереди и radios возвращены. Слышимость человеком не заявляется.

После лишних BACK был случайно открыт предыдущий Stable task. Новые загрузки,
очистка или restore Stable не выполнялись. Сверка свежих pre/final экспортов:
все table hashes, включая song/playlist/queue, идентичны. Временные изменения
sort/view возвращены к исходным effective defaults (GRID/descending=true);
три ранее отсутствовавших preference keys теперь явно содержат эти defaults.
В приватный UI helper добавлены foreground package guard и обязательный fresh dump.
Результаты offline/EOS проверены по package во всех XML: именно Preview.

Создан только локальный Preview fixture B3-Control-20261015 через штатный M3U8
импорт:11tracks,2existing+9new,0invalid/local unresolved/duplicates, никаких
account writes. Третий контрольный файл пережил rejected IOS HTTP403 → свежий
WEB_REMIX stream, полный body3795507bytes/113931ms; final Download state подлежит
сверке. Исходные A/B не удалялись. Mixed playlist с active+missing показывает
только Отмена, но не Загрузить — подтверждено actual Preview menu и source path
getDownloadState → DownloadGridMenu/LocalPlaylistHeader. Это блокирует P0-12/P1-04.

Минимальный B3 fix: в общих bulk menus и header разрешить «Загрузить» для missing
элементов параллельно отдельной отмене текущих; ready/active skip по прежнему
production preflight. Не менять одиночный download, retry/cache/network/signing.
Проверка: actual device RED menu → GREEN оба действия; targeted download/state
suite, Core JVM/lint/release build; точная новая APK/signature/source receipt и
продолжение P0-12/P1-04..09/P2-05/06. B3 остаётся ACTIVE, следующие этапы закрыты.

### 2026-10-15 — checkpoint перед лимитом: menu GREEN, counters/Flow fix, B3 не закрыта

По запросу владельца собран [полный план продолжения](V92_B3_CONTINUE_2026-10-15.md)
для этого же чата. Menu APK a1a52c80107b37ab7cf4524edc16f0081e8a4a632f240a3aa2cdf7f754b6b2d1
установлена и прошла actual Download+Cancel/header screenshot; preflight3completed+
1queued+7new, без повторов ready/active. Её source96 manifest a4273518…b5bee7;
Core439+439 и Full439=1317PASS, оба Core lint0errors; подпись/alignment/update PASS.
Queue1 network loss/background/force-stop/cancel дала0active markers и сохранённые
3initial completed; полный batch до конечных outcomes ещё не принят.

Найден счётчик, включавший sentinel0/1, и review blocker отсутствия Song/Map
наблюдения в RawQuery artist/album lists. Исправлены три DAO, без schema change;
10real Room tests включают continuous0→1→0 и queued filter visibility.
Расширение4из10RED →10GREEN, related selected Gradle run SUCCESS.
Текущий source100 manifest5992d5e5…f7099; свежая3variant JVM матрица
StableCore449+PreviewCore449+StableFull449=1347PASS, по75suites,0fail/error/skip.
Lint/minified release pipeline ещё выполняется (session18596). Новая ready APK
ещё не проверена/не установлена. Промежуточный99-file count build не финален.

P1-07 synthetic presence fixture только создан/просканирован, missing/recovery не
выполнены. Перед checkpoint Main-folder штатно Reset→ОК, Preview перезапущен;
собственный файл не перемещён/не удалён. Нужен fresh native backup для cleanup
marker proof; синтетический1s файл не считать YouTube offline success. Настройки
VPN не менялись. B3 ACTIVE; все незакрытые gates и Stable incident/defaults
прозрачно перечислены в checkpoint, следующая задача не открыта.

### 2026-10-15 — после checkpoint: ready build/lint/update и backup preservation GREEN

Продолжение B3 по прямому «Продолжай». Branch/HEAD/worktrees и100source hashes
совпали с ready manifest5992d5e51036d179e97fba5da379bd36f1eb1dd009e6b7cdf3807cd6ee6f7099.
Запущенная до лимита release pipeline завершилась BUILD SUCCESSFUL5m14s;
оба Core lint0Error/Fatal, прежние340/338Warnings.1347JVM PASS остаются привязаны
к этому же source. Новый Preview universal APK SHA256
 aa4cd8230aa394a3ec7f5cb30b899bf9071ba4f8e8bd7bba2533e395e2590de4:
sole expected signer/version0.11.1/code92/package/16KiB alignment PASS; update-r
без очистки данных SUCCESS, извлечённый installed APK hash точно совпал.

До update штатный fresh Preview backup CRC/quick_check/FK PASS,2965songs/4playlists,
1221occurrences/18queues/3101queueitems.3initial completed dates сохранены,
active markers0; synthetic control3 date/path очищены после сброса папки.
Случайный SAF destination Main учтён: backup экспортирован в собственной Main,
приватная копия получена; никаких широких scans/перемещений чужих файлов.
Следующий device gate: mixed queue1 на ready APK; до запуска header5/11completed.
B3 ACTIVE; B4–B6/F1–F3/публикация/commit не начинались.

### 2026-10-15 — ready mixed UI/count GREEN, queue1 terminal и ручной retry

Exact ready APK aa4cd823…590de4. Actual header/menu одновременно Download+Cancel;
постановка active job сохранила5/11ready, после completion UI обновился6/11→7/11→8/11.
Preflight5completed+1queued+5new, без дублей. Radios возвращены exactly к свежему
beforeairplane0/wifi1/mobile1; это новый snapshot, старое mobile0 не применялось.
Queue1 дошла до8fixture completed и3finite failed,0visible active. Fresh native
midpoint backup quick_check/FK PASS:control3,8,11notcomplete, остальные8complete.
Control8failed после намеренногоoffline (UnknownHost), manual retry после восстановления
сети завершился4539302/4539302. Control3UNPLAYABLE, synthetic11ERROR/REQUEST_ERROR;
это отдельные конечные результаты, не зависание всей очереди. Финальная сверка
готовых/marker после temporary external-file scenario ещё обязательна.

Body metrics различаются: один retained-partial transfer3736545bytes/728ms;
другойwhole4275173bytes закрыл потоки1736704/209137ms и2538469/429ms;
ещё4173382/132036ms. Retrycontrol8 закончен, tail2900902/403ms.
Закрытие HTTP-потока само по себе не доказывает сбой или complete: completion
подтверждается отдельно DownloadManager. Низкая скорость воспроизведена на части
потоков, root cause (CDN/route/transform/Range) пока не установлен, universal speed
claim нет. Safe metrics JSON и raw logs приватны. UI responsive; один memory
snapshotTOTAL_PSS171299KiB/RSS263960KiB не объявляется baseline/улучшением.

Issue16обновлена сегодняшними source/APK/UI/count/partial queue evidence и OPEN/
needs-device-check. B3ACTIVE; concurrency2/3/offline/missing/migration/performance/
finalStable gates остаются. Собственный12699byte synthetic file для basic missing
scan зарегистрирован и перемещён только внутри собственной test root с hash guard;
проверка/восстановление ещё выполняются. Это не реальный YouTube file acceptance.

### 2026-10-15 — телефон освобождён, владелец забрал; продолжение только локально

По запросу владельца завершён только текущий basic missing-file scenario.
Synthetic12699byte fixture: present→ready/path, перемещение собственного файла
с hash guard→native rescan→ready/path cleared, восстановление→native rescan→ready.
Штатно сброшены Main/Extra к пустым, Preview перезапущен; final native backup
CRC/quick_check/FK PASS, synthetic marker/path снова cleared.9реальных fixture
controls1,2,4,5,6,7,8,9,10completed;3UNPLAYABLE и11ERROR/REQUEST_ERROR конечные,
active markers0.3initial completed dates и все playlist/occurrence/queue table
hashes сохранены. Synthetic file не считается целым YouTube transfer.
Это basic missing-file GREEN; migration/staleCOMPLETED-index/unreadable-provider
и offline checks этим не доказаны. Whole-cache migration не выполнялась.

Телефон освобождён, отправлено отдельное уведомление; владелец подтвердил, что
забрал. После release ADB не выполнялся. Phone release receipt и native final
snapshot приватны. Не возобновлять device gates без новой явной доступности.

Следующая локальная работа B3: проверить, что migrateCachedDownload копирует
ровно подтверждённые indexed bytes. Гипотеза из source: file.copyTo читает физический
EOF, а validator допускает дополнительный хвост/внедиапазонные spans; destination
может получить лишние bytes перед удалением cache. Сначала реальный SimpleCache
регрессионный RED, затем только доказанный минимальный fix и GREEN/review.
Это отдельная целостность файла, не объявленный root cause медленного CDN.
Новые phone PASS после source delta не переносить автоматически на следующую APK.

## Локальное продолжение после освобождения телефона

Финальный native Preview snapshot перед паузой:9real fixture controls completed
(1,2,4,5,6,7,8,9,10),0active markers;3initial completed timestamps сохранены.
Временные dlPath/dlExtraPath пустые, synthetic control3 marker/path cleared,
плейлисты/occurrences/queue hashes не изменились. Телефон освобождён и владелец
подтвердил, что забрал. После этого обращения к устройству запрещены.

В локальном SimpleCache тесте подтверждён migration integrity defect:
3новые regressions из7RED — физический appended tail, detached span pastEOF,
final indexed span crossing expectedEOF. Unbounded file.copyTo мог включать
эти лишние bytes и затем удалить sourcecache после save. Минимальный fix
копирует только indexed/expected range, проверяет contiguous coverage и число
bytes; при truncation/gap бросает IOException до save/delete. Related GREEN
выполняется, независимый targeted read-only review запрошен. Это отдельный
локально воспроизведённый дефект, не доказанная причина медленного телефона.

### 2026-10-15 — владелец вернул телефон; local migration7GREEN/review без blockers

Владелец явно сообщил «Телефон вернул»; прежняя временная пауза снята.
После освобождения и до этого сообщения ADB не выполнялся. Локальный migration
suite7PASS после3RED; related cache/registry selection GREEN. Одно независимое
read-only review exact2-file delta: Critical/Important нет. Minor: дополнительные
гонки read-time truncation/изменения coverage отдельно не инсценированы; guards
fail before save/remove. Хранение whole file в памяти — inherited, не новый fix.
Current102non-MD manifest48021430623d8f2d82ff898da50f8e5a559b060d9fa28d01bf205ebb254dfd3c.
Полный3variant matrix/lint/minified Preview pipeline выполняется (session4385),
старый source100phone baseline frozen. После GREEN/new receipt — fresh native
backup/Preview update, затем продолжить обязательные B3 concurrency/offline gates.

### 2026-10-15 — качество: замечание владельца и отложенный F4

Владелец прослушал около3секунд offline control8: явный сбой не заметил, качество
субъективно кажется низким. Не считать это полной audio acceptance. Actual stored
format251/audioWebM/Opus/48000Hz/144731bit/s/4539302bytes, preferenceHIGH; sample
девяти завершённых controls136544..152995bit/s (не полный список offered formats).
PlaybackState offline control8:3start→middle141541ms→nearend273821ms→1/EOS283062ms,
buffer283061,error=null. Repeat и radios восстановлены. Это warm-process test
на source100/ready APK aa4cd823…590de4, не cold и не новая migration APK.

Запрос гибридного офлайн сохранения записан в F4; реализацию владелец явно отложил
до исправления всех B. Онлайн сохраняет исходный поток. Увеличение bitrate при
перекодировании не обещается как восстановление качества без потерь.

Migration source102 прошёл1356JVM tests (452×3,75suites/variant,0fail/error/skip),
оба Core release lint0Error/Fatal (340/338Warnings), minified Preview SUCCESS4m30s.
APK a7139a7b1de0071b69df3b771d531a94cef6e7660eeb77f19212d4a9d45f7688:
cert/version/package/16KiB alignment PASS, update-r и extracted installed hash PASS.
Fresh native preinstall backup integrity/FK PASS. Source fingerprint48021430…dfd3c.
B3 остаётся текущей. Подготовка concurrency2: только собственные новые control4/9/10
copies допускаются к повторной загрузке, все отсутствовали в initial library;
первоначальные3completed не удалять. Новых quality behavior изменений нет.

### 2026-10-15 — повторная пауза и новое явное возвращение телефона

Владелец вновь забрал телефон, затем сообщил «Телефон вернул». Во время паузы
device действия не выполнялись; приёмка B3 возобновлена. Нормативный верх плана
исправлен: source102/migration APK/1356PASS заменяют устаревший current source100
и WAITING_DEVICE. Исторические записи сохранены. F4 только backlog по прямому
запросу, без encoder или изменений онлайн/скачивания.

### 2026-10-15 — concurrency2 terminal и diagnostic Range RED→GREEN

После повторного возвращения fresh native Preview export round2-return-final:
ZIP CRC/quick_check ok,FK0;2965songs/4playlists/1221occurrences,18queues/3101items.
Собственные повторно загруженные controls4/9/10 имеют completed markers;0active,
3initial completed dates сохранены. До паузы2live streams прошли intentional
6s network loss, радиофлаги возвращены. Офлайн всех3ещё выполняется; terminal
marker сам по себе не считается offline PASS. Private evidence outertune-phone-20261015.

Для разбора slow first body / fast tail добавлены только numeric rangeStart/
rangeLength в first-byte transfer metric.2новых Robolectric tests сначала FAIL
именно из-за отсутствия полей, затем2PASS; вместе с cache/migration11PASS,0fail.
Тесты проверяют reuse одного источника/разные ranges,unknown-length,start безinit,
local/zero-byte ignore и отсутствие synthetic URI/key/auth/cookie в logs.
Source103 manifest3a3fc0aeb955f85fb0a9032113d9fd1dfa0467e806c6455e64bccac0b8d2d13a;
старая APKa7139a7b…f7688 пока остаётся установленной. Новый matrix/lint/release
выполняется. Это наблюдаемость, не доказанное ускорение; Range/itag/HTTP/quality
поведение не менялось. Private rollback/logs outertune-b3-local-20261015/range-*.

Concurrency2 offline controls4/9/10 accepted on exact migration APKa7139a7b…f7688:
default network none before cold process(control4; control10 cold repeat),
middle/near-end and EOS263248/366868/237387ms,error=null. Во время первого
control10 near-end snapshot state6 был transient buffering; bounded wait
дал state3и EOS, не persistent failure. Два private harness issues (CRLF
media_session parser, совпадение row/mini-player title) исправлены; первые
неудачные scripts не выданы за app failures/PASS. Radios/repeat restored,
playback paused. Это decoding/EOS, не full human listening acceptance.

### 2026-10-15 — source103 matrix/build и новый preservation blocker

Source103 diagnostic manifest3a3fc0ae…d2d13a: свежие454×3=1362JVM PASS,
76suites/variant,0fail/error/skip; оба Core lint0Error/Fatal, signed minified
Preview build SUCCESS4m26s. APK ea4653ef36c228deddcf749bb2a54db69825a31cba6ad2ae710b9d5789dc9796:
единственный ожидаемый Preview signer/package/version/16KiB alignment PASS,
source manifest перепроверен. APK пока НЕ установлена; phone source102.

Fresh native pre-update Preview export range-before-update CRC/quick_check/FK
PASS, песни/плейлисты/occurrences прежние. Но queue18/3101→17/3100 после offline
play scripts;1старейшая single-item queue отсутствует,2common queue identities
показывают изменённые single-item contents/titles. Не объявлять все queue данные
сохранёнными и не считать это автоматически допустимым результатом playback.
Новые device tests/установка приостановлены до source-grounded разбора; backups
сохранены, restore/clear/uninstall нет. Независимый узкий read-only review запрошен
по requesting-code-review. Random-ID collision пока гипотеза; источник проверить.

Владелец отдельно уточнил slow downloads: подтверждено, что это текущая B3 задача,
НЕ исправлена/ускорение не доказано. Отправлено notification-question со статусом,
владелец нажал «Принял информацию». Обязательно отправить отдельное такое уведомление
после доказанного исправления скорости (либо явный итог при завершении B3);
не путать диагностическую APK/успешный download с проверенным ускорением.
Issue16обновлена terminal/offline/source103checks и preservation discrepancy,
остаётся OPEN/needs-device-check. F4 не реализуется.

B3 preservation fix brief: независимый read-only review подтвердил duplicate-ID
replacement mechanism; точный RNG trigger остаётся гипотезой. Изолировать прежний
непроверенный candidate в internal overload QueueEntity.generateQueueId(occupied,
candidate); production QueueBoard вызывает allocator ДО eviction. Сначала тот же
старый return candidate без защиты: deterministic collision+real Room saveQueue
RED(title/ordered repeated members сохранены,3distinct IDs). Потом минимальный
probe increment/Long wrap до свободного ID. Свободный candidate не менять.
Без RNG/dependency/schema/version changes и без async queue rewrite. Separate
backup recovery не подменять автоматическим whole-library restore.

### 2026-10-15 — B3 queue collision regression RED→GREEN

Изолирован прежний unchecked candidate в internal overload QueueEntity; baseline
без guard сохранил прежнее поведение. Настоящий Room saveQueue/readQueue test
с3different titles и forced candidate42 ожидал3queue, получил1(RED);
wrap boundary тожеRED, свободный candidatePASS. Минимальный guard increment/wrap
проверяет текущие master IDs ДО eviction в QueueBoard. После fix3queue tests
+2range tests=5PASS. Dynamic MusicService/addQueue не подменён mock harness;
production wiring проверен source-review. Независимый final3-file review: blockers
нет; общая latent async save/prune lifecycle отдельно не переписывалась.

Source106 manifest2dfe5c65a1a2b151c472a86bb271d05e544d556a1df16217be0af7c69564db99;
fresh457×3=1371PASS,77suites/variant,0fail/error/skip,2m8s. Lint/release pipeline
выполняется. Fresh native queue-fix-before-update snapshot17/3100,quick_check/FK
PASS,0новых queue действий; rollback приватный. Локальный recovery rehearsal
в копии range-before-update восстановил только оригинальные queue18и3101members
из preview-before, сохранив every other table including sqlite_sequence/settings
побайтно по content hashes. Archive CRC/quick_check/FK PASS; на телефоне НЕ применён.
Финальный recovery строить заново от последнего quiescent native snapshot,
проверить owner edits/все original songIds/maxQueues>=18; после native Restore
обязателен fresh export/сверка. Native restore service teardown может ещё держать
старый board — current risk, не PASS; при несовпадении остановить и разбирать
lifecycle отдельно. Stable не восстанавливать/не обновлять.

### 2026-10-15 — source106 установлен, concurrency3 возобновлена

Новый source106/1371PASS прошёл оба Core lint0Error/Fatal(340/338Warnings),
minified Preview SUCCESS4m45s. APK99fb05b5…92674c,sole expected Preview signer,
package/version/16KiB alignment PASS; native update-r без очистки SUCCESS,
extracted installed APK hash совпал. Первоначальный foreground guard остановил
раннюю input попытку во время launch transition; bounded explicit Preview launch
и fresh focus подтвердили Preview. Чужое приложение input не получало.
Parallelism3выбран native Storage; допускается удалить/повторно скачать только
свои controls4/9/10, которых нет в preview-before. Queue recovery пока не применён,
3initial completed не трогать. Скорость пока unresolved, F4 не реализуется.

### 2026-10-16 — новая пауза телефона, локальная работа B3

Прямой запрос владельца: «Продолжай пока все работы без телефона которые можешь
сделать». После сообщения никаких device calls; native batch3 был запущен ранее,
скрипт запуска завершился, активных ADB monitoring scripts нет. На телефоне может
продолжаться уже поставленная приложением очередь; не объявлять её завершённой
и не обращаться ради отмены/проверки. Source106/installed99fb05b5…92674c frozen.
Локально продолжать B3 по saved evidence и reproducible regressions, без B4–B6/F.

Локальный B3 brief16октября: проверить QueueDao.updateAllQueues, где @Transaction
оборачивает launch отдельной IO coroutine вместо всей prune/update операции.
Регрессия на настоящей Room DB: trigger abort второго update после удаления
третьей queue; caller должен получить failure, все исходные queues/members и
metadata должны остаться. Для прежнего detached exception bounded latch и
временный default uncaught handler только для synthetic forced failure, без
пропуска неожиданных ошибок. Затем минимальное удаление внутреннего launch,
сохранение существующего @Transaction/IO callers, success/reorder и rollback
GREEN. Не заявлять этим исправление stale snapshot ownership/restore lifecycle
или скорости CDN; телефон на паузе. Source106installed остаётся frozen baseline.

Atomic queue persistence: expanded old RED expected([1,2,3],failure=true),
actual([1,2],false). Minimal removal of inner IO launch retains all writes in
Room @Transaction; selected queue/backup/restore suites GREEN51s. Отдельный
disk-backed Room/production installRestoredFiles test: closed old DAO rejects
late snapshot and restored queue99 survives (PASS). Первоначальный Windows
fixture path error устранён короткими test/file names; не выдаётся за app RED.
Реальный Android service lifecycle по-прежнему requires device, без утверждения
о всём restore flow.

Следующий локальный B3 brief: MusicService.saveQueueToDisk вызывает prune даже
когда qbInit=false и board ещё пустой; комментарий уже описывает ранний teardown.
Выделить прежний persist path в маленький production QueuePersistence helper
без изменения поведения; Room regression uninitialized empty сохраняет3queues
(старый path удаляетих), initialized explicit-empty по-прежнему очищает очередь,
initialized nonempty сохраняет position/ordered members. После assertion RED
минимальный guard !initialized return; сервис передаёт qbInit snapshot ДО
чтения board. Не менять очередь после init/эвикшен/настройки/схему или сеть.

B3 local111 candidate после phone pause: QueueDao atomic prune/update +
MusicService initialized-before-snapshot guard в QueuePersistence. Old early-stop
Room RED expected[1,2,3],actual[]; guard→selected5suites/28PASS. Source111 manifest
90916a8a9ba2e1de06e9c65d4cf12f9b14cecf69cdd789b72b662e2788332d63.
Full3variant/lint/minified Preview выполняются; на телефоне frozen106. Независимый
узкий review новых5files: blockers нет, IOcallers/Roomtransaction/flagordering
проверены. Closed DAO lifecycle test — localRoom, не весь Android service flow.
Остаются shared mutable snapshots/re-init/stale competing jobs как пределы;
их не объявлять причиной конкретного телефонного сбоя без отдельной регрессии.
Recovery helper дополнительно отклоняет неизвестные queues, изменённые metadata/
ordered members/shuffle и изменённый относительный порядок surviving original
queues. Rehearsal на старом queue-fix-before-update snapshot: own temporary2,
unknown owner edits0,queue18/3101restored only in private copy,other tables
(including sqlite_sequence)/settings unchanged,CRC/quick_check/FK PASS.
Это не свежий телефонный snapshot16октября и не применённое восстановление.

### 2026-10-16 — завершение доступной локальной части B3, device gate сохранён

Точный source111 manifest90916a8a9ba2e1de06e9c65d4cf12f9b14cecf69cdd789b72b662e2788332d63
после сборок снова совпал. Fresh matrix:StableCore463+PreviewCore463+StableFull463
=1389PASS,79suites/variant,0fail/error/skip. Команда :app:testStableCoreDebugUnitTest
:app:testPreviewCoreDebugUnitTest :app:testStableFullDebugUnitTest --max-workers=2.
Затем :app:lintStableCoreRelease :app:lintPreviewCoreRelease
:app:assemblePreviewCoreRelease --max-workers=2:BUILD SUCCESSFUL4m58s.
Lint0Error/Fatal,340/339Warnings. Preview339вместо исторических338: в затронутых
Kotlin файлах нет lint findings; текущий межвариантный countdiff относится к
NewerVersionAvailable, cached version metadata различаются. Версии зависимостей
не обновлялись; нулевой warning count не заявляется.

Новая локальная Preview APK SHA256a98acb36fc0d3ee56fadc0a02abefff6deea0143fcbb429238b9f10b0b914a0a:
sole original signer25f64fa0…bf63/package/version0.11.1/code92/16KiB alignment
PASS, source manifest rebound. Private artifact/receipt queue-local-preview.apk/
queue-local-apk-receipt.json и queue-local-*.logs в outertune-b3-local-20261015.
На телефон НЕ установлена. На устройстве остаётся source106/APK99fb05b5…92674c.

Независимый narrow review: блокеровнет. Guard не закрывает недоказанные гонки
re-init/поверхностных mutable snapshots/competing Board jobs; closed DAO тест
не равен реальному Android service lifecycle/restore. Aislop Kotlin unsupported:
без CLI score/установки зависимостей, native compiler/tests/lint и manual review.
README EN/RU проверены: не заявляют новый accepted pair/speed guarantee; draft
CHANGELOG/release notes обновлены только относящимися queue safeguards.
Issue16обновлена этими source-bound результатами и остаётся OPEN/needs-device-check.
Git diff --check PASS (line-ending warnings не defects); статус/links/mirror
проверены отдельно. Commit/push/publication/version/tag и B4–B6/F не начинались.

Следующий первый шаг ПОСЛЕ прямого возвращения телефона: exact installed/state
и исход запущенного до паузы batch3, fresh native Preview backup и integrity/
preservation compare. Снять уже доступные numeric Range metrics source106,
не повторять удаления/постановку слепо. Для нового111candidate требуется
обновление без очистки и относящаяся phone acceptance; продолжить offline/
restart/network/performance и безопасный queue recovery только от нового
quiescent snapshot с owner-edits guard и immediate post-restore native export.
Параллельность вернуть к исходному1; initial3downloads/VPN/Stable не изменять.
Скорость не объявлена исправленной, отдельное уведомление по её реальному
исправлению обязательно. B3WAITING_DEVICE/неDONE, телефон PAUSED.

### 2026-10-18 — повторный B3local, затем разрешён B4local

Прямой запрос владельца разрешает после повторного локального прохода B3
перейти к локальной B4 без закрытия device gates B3. Телефон PAUSED: никаких
ADB/чтения/установок; B5/B6/F/публикация/commit не разрешены. Source111 manifest
90916a8a…8332d63 свежо совпал по всем111файлам. Сначала B3: проверить real
SimpleCache read-time truncation/потерю покрытия после successful preflight;
ожидается IOException до save/remove и сохранение оставшихся bytes. Три
детерминированных сценария без sleeps/production hooks. Независимый narrow
review остаточного migration бага не нашёл; предложены эти проверки.
Queue re-init/shared mutable snapshots/competing jobs остаются отдельными
рисками; не переписывать lifecycle по догадке. После B3local результата —
B4 source/ACK/readback/ownership/transport regressions, без account writes.
Случайный private log в основном checkout сохранён вне Git без печати данных.

B3local18октября:5selected suites/21PASS (DownloadManagerOt10, QueueIdentity3,
QueuePersistence5, QueueRestoreLifecycle1, DownloadTransferMetrics2),0fail/error/skip.
Команда :app:testStableCoreDebugUnitTest --tests '*DownloadManagerOtTest'
--tests '*QueueIdentityTest' --tests '*QueuePersistenceTest'
--tests '*QueueRestoreLifecycleTest' --tests '*DownloadTransferMetricsTest'
--max-workers=2, BUILD SUCCESSFUL1m. Новые3cache read-time проверки сразу
GREEN: действующие guards уже защищают от truncation/потери leading/trailing
coverage; это дополнительная проверка, не новый production fix/ускорение.
Локальных оснований менять CDN/Range/itag нет. Queue re-init/shared mutable
snapshots/competing jobs требуют отдельного runtime reproduction; не выдаются
за закрытые. B3 возвращается WAITING_DEVICE, теперь ACTIVE только B4local
по прямому запросу18октября. Evidence: outertune-local-20261018/b3-recheck.log.

B4local brief18октября: (1) перенести существующий DB/ACK path из Compose
в internal extension в ConfirmedPlaylistAddition без изменения поведения;
это даст real Room coverage именно production commit, а не копию lambda вtest.
Проверить отсутствие POST/local commit после снятия isEditable у выбранной
цели, сохранение подтверждённых50до следующего POST,101ordered occurrences,
transaction abort, lost ACK/readback и local-only rows. RED прежде guard.
(2) OnlinePlaylistViewModel сейчас принимает self-loop/repeated continuation
и параллельный stale ответ: проверить bounded single fetch/полноту/сохранение
прежних songs и token для retry. RED→минимальный guard/serialization→GREEN.
(3) проверить целиком source continuation/identity, новые цели/ACK wire suites;
никаких account calls. Rollback исходников приватно outertune-local-20261018.
Все изменения в существующем dirty worktree, без schema/deps/version changes.

B4local:6new regressions действительно RED (readonly remote/local target,
неполный/неоднозначный source, incomplete/selfloop/stale continuation), затем
GREEN с минимальными guards и Mutex. Production DB/ACK flow вынесен из Compose
в существующий ConfirmedPlaylistAddition; UI вызывает именно его. Реальная
Room покрывает101ordered mixed occurrences, ACK commit до следующего send,
отмену между batches, forced transaction failure, same-name/new-empty target.
Интеграция real production mutationClient + настоящий loopback socket + Room:
первая порция50commit до второй1, вторая applied и response lost; ровно2POST,
один readback восстановил51distinct target memberships, outcome остаётсяfailure.
Actual YouTube endpoint не вызывался: loopback использует production transport,
body/ACK parser и тот же DB coordinator; отдельный wire suite покрывает API path.
Full source2pages/51same video+distinct set IDs принят; repeated set across
pages отклонён передmetadata insert. :innertube:test + targeted app BUILD
SUCCESSFUL18s, live testsSKIP; полный3variant matrix выполняется. Evidence:
outertune-local-20261018/b4-red.log,b4-green.log,b4-integration.log,source manifest.

### 2026-10-18 — локальная B3→B4 завершена, phone gate сохранён

Source114 manifest7fbc6023f6ef5937ec67cc19f3395e2f7a4adf47fac3ac40fefb3c11d4e462b6.
Итоговая post-latch команда :app:testStableCoreDebugUnitTest
:app:testPreviewCoreDebugUnitTest :app:testStableFullDebugUnitTest --max-workers=2:
BUILD SUCCESSFUL1m50s,483×3=1449PASS,80suites/variant,0fail/error/skip.
Предыдущий0cdb…matrix тоже1449PASS; после него изменён только concurrency test,
который теперь блокирует первый HTTP до входа второго caller(UNDISPATCHED),
без sleep и с finally release. Новая полная matrix привязана к7fbc…source.

:app:lintStableCoreRelease :app:lintPreviewCoreRelease :app:assemblePreviewCoreRelease
--max-workers=2:SUCCESS5m31s; lint0Error/Fatal,340/339Warnings+3Hints. Upstream
Compose mapping/Gradle deprecations сохранены в логах, не объявлены устранёнными.
Minified universal Preview30b73774a4d3e868041395d615b76f8ccbe3dd86a9d15292466ad5874ddaed9c:
sole original signer25f64fa0…bf63/package/version0.11.1/code92/16KiB PASS.
Во время release изменён только test file; main114 fingerprints оставались
неизменными, финальный manifest/APK снова сверен. APK НЕ установлена/не опубликована.
Private receipts/копии XML/logs/rollback: outertune-local-20261018. Translation audit
51locales/580keys/0defects; diff/link/mirror audit выполняется отдельно.

Независимый final review production/test wiring: Critical/Important нет.
Первоначальный minor о scheduling в concurrent test устранён latch/UNDISPATCHED;
review уточнения без замечаний, повторный full matrix GREEN. Source guard
ограничен переносом; global completed()/LM/album/download behavior не переписаны.
Real socket uses production mutationClient/body/ACK parser и coordinator/Room,
но не вызывает настоящий authenticated YouTube endpoint. Server policy для
повторов/newly-created readiness, rendered UI/cold restart требуют device/account.

B3 WAITING_DEVICE: скорость всё ещё unresolved; новый CDN/Range/bitrate fix не
придуман. Повторный B3local21PASS добавил3actual read-time cache guards checks.
Существующие re-init/shared mutable queue/competing jobs риски не объявлены
закрытыми и не доказаны как причина телефонного сбоя. B4 WAITING_DEVICE/local
часть завершена. Никаких ADB/device calls/account writes после паузы; source106
и batch3outcome frozen unknown. Recovery не применён. B5/B6/F, commit/push,
новая версия/tag и публикация не выполнялись. Первый следующий шаг — п.3выше
после явного возвращения телефона, без повторения уже завершённых local checks.

Финальный audit18октября:9entry/status docs побайтно совпали между checkout,
0missing local links,git diff --check PASS обоих checkout. Все114source hashes
и состав dirty non-MD совпали с7fbc…manifest; HEAD/tag неизменны; предыдущая
private APKa98…сохранена. Issues16/17обновлены, тела после update подтверждены,
обеOPEN/needs-device-check. Полный аудит:private b4-final-audit.json.

### 2026-10-19 — B3 device/speed acceptance возобновлена

Прямой запрос владельца вернул телефон для B3, приоритет slow transfer. Весь
source114 manifest7fbc…и private Preview30b737…снова совпали; повторная JVM/build
без изменения source не нужна. До update: сохранить installedAPK/state/logs,
исход queue3 и fresh native Preview/Stable export, сверить integrity/owner edits.
Не удалять original3completed/VPN/чужие файлы, не применять старый recovery.
Методика speed: тот же доступный control/quality/representation/маршрут/parallelism;
разделить resolution, request→firstbyte, body bytes/time, numeric position/length,
retry/failures; повторные cold/warm/full/range cases минимум3на каждой стороне.
До production fix зафиксировать baseline и критерий: median full transfer ≥2×
либо доказанное устранение повторяемого slow first-body участка без ухудшения
целостности/cancel/restart. Если причина не установлена, не менять Range/URL
наугад и не заявлять универсальный Mbps. Raw evidence только в private
outertune-phone-20261019. Отдельное notification-question после доказанного
speed fix остаётся обязательным. B4account/B5/B6/F/release не разрешены.

### 2026-10-19 — snapshot/update/диагностика до первого байта; телефон освобождён

ADB сначалаunauthorized, владелец разрешил системный USB prompt. До update:
installed Preview source106/hash99fb05b5…92674c, version92; процесс не работал,
старые Range transfer events не сохранились. Fresh native Preview integrity/FK
PASS:2965songs/4playlists/1221occurrences/17queues/3100items; все9доступных controls
ready, включая4/9/10после batch3. Это terminal snapshot, не proof peak3/скорости.
Original3completed dates сохранены. Fresh native Stable backup также PASS:
2983songs/3playlists/17queues; новые owner данные не сравнивать с устаревшим
whole-library snapshot и не перезаписывать его. Archive/raw data только private.

Preview114/30b73774a4d3e868041395d615b76f8ccbe3dd86a9d15292466ad5874ddaed9c
установлен update-r без clear; извлечённый installed hash совпал. Parallelism
штатно возвращён1. Own control10отсутствовал в initial library и не localPath;
только его копия удалена для cold retest. На этом маршруте первый байт не
получен:0transfer events/0bytes; player_js outcome failed/InterruptedIOException
повторился. До полного URL resolution тело не началось. Это другая фаза, чем
прежний slow first-body; Range-гипотеза сегодня не измерена и speed fix не доказан.

Текущая задача остановлена native Cancel:STATE_STOPPED1/stopReason1/0bytes.
Финальный native Preview CRC/quick_check/FK PASS: counts прежние; playlist/
playlist_song_map/queue/queue_song_map hashes совпали с fresh before. Original3
completed dates сохранены; active Song markers0. Own control10временно неready
и требует retry позже; остальные контролы не удалялись. Radio flags0/1/1
неизменны, Preview не играет, parallelism1; VPN не переключался. Recoveryнеприменён.
Phone release receipt:private outertune-phone-20261019/phone-release-receipt.json.
Никаких device calls после этого release до явного возвращения владельцем.

Следующее локально: разобрать доступные startup timeout stages; DEBUG stage logs
в release недостаточны для времени STS/PoToken/main request. Проверить короткую
обезличенную INFO telemetry регрессиями, не заявляя её speed fix. Изменение
Range/known contentLength пока не делать по догадке: source review подтвердил
0/UNSET→noRange, p/UNSET→openRange и риск раннего EOF/неверной length.
После нового возвращения — сеть/endpoint readiness и новые phase measurements,
сопоставимые cold/range cases; не считать0bytes доказательством медленногоCDN.

### 2026-10-19 — локальная диагностика подготовки потока (до реализации)

Владелец подтвердил, что забрал телефон; PAUSED до нового явного возвращения.
Гипотеза для проверки: release скрывает DEBUG времена STS/PoToken/resolution,
поэтому captured player_js timeout нельзя корректно распределить по этапам.
Изменить только WebPlayerPreparation, retryPlaybackResolution и их реальные
Robolectric tests: ограниченные INFO start/end события, анонимный session counter,
монотонное elapsedMs, available/unavailable/failed/cancelled/timed_out исходы.
Не печатать ID/URL/visitor/token/exception message и не менять timeout/retry/
Range/авторизацию/мемоизацию. Проверить RED→GREEN, отмену владельца против собственного
budget, отсутствие секретов и лишних событий при memo hits; затем app suites,
release lint и minified Preview. Изменение закрывает пробел диагностики, а не
критерий ускорения B3. Локальный rollback: private outertune-local-20261019/*.before;
сохранить предыдущие APK/receipts и все остальные dirty изменения.

Локальный source review Media3: приложение использует включённые исходники1.8.0.
Реальный путь DownloadManager→ProgressiveDownloader→CacheWriter→downloadCache→
resolver→playerCache→OkHttp; withResolvedStream сохраняет position/length.
HttpUtil даёт0/UNSET→без Range, p/UNSET→bytes=p-, p/L→конечный диапазон.
Форматная длина закреплена в custom LENGTH_KEY, не standard KEY_CONTENT_LENGTH;
она не делает первый DataSpec конечным автоматически. Это различие в коде,
не доказательство CDN throttle. Ручной Range может дублироваться с Media3.
При будущем изменении known length обязательны реальные two-cache/resolver/HTTP
fixtures: cold/resume/finite holes,200ignoredRange/206, short/truncated EOF,
точные bytes/hash и сохранение representation. Одна конечная длина без проверки
целостности может позволить CacheWriter принять укороченный поток; поэтому
production Range/length сейчас не менялись.

Разбор timing из saved log: first player_js failure60.024s после DOWNLOADING,
second150.063s; native Cancel168.263s, bytes0. Совпадение интервала90.039s
с resolution budget90s допускает повторный заход Media3 после первой неудачной
resolution; это гипотеза, а не установленный порядок запросов (старые DEBUG
start/end отсутствуют). Новые anonymous session counters нужны в том числе для
разделения внутренних attempts и новых resolution при retry Media3. Проверять
сначала parallelism1. Точного endpoint/активного маршрута saved logs не установили;
connectivity dump с историческими request types не считать доказательством VPN path.


### 2026-10-19 — локальный диагностический проход завершён; следующая проверка после возврата

Delta к source114/7fbc…только WebPlayerPreparation.kt, YTPlayerUtils.kt и
WebPlayerPreparationTest.kt. INFO пары start/end для timestamp/token, resolution
и attempts, анонимный process-local counter и монотонное время; memo hits молчат.
Внешняя отмена/parent timeout пробрасываются, прежний budget failure остаётся
IOException; без новых retry/тайм-аутов/Range/credentials/зависимостей. Логи не
выводят track ID/URL/visitor/token/exception message. Не измеряют каждый inner
player HTTP request отдельно, поэтому точный endpoint остаётся неизвестным.

RED: :app:testPreviewCoreDebugUnitTest --tests '*WebPlayerPreparationTest'
17tests/5expected failures до INFO реализации. GREEN: тот же production flow
и StreamUrlResolutionTest/DownloadTransferMetricsTest —24PASS; теперь18preparation
тестов, включая parent timeout, pending-start, bounded memo logs и privacy.
Полная :app:testStableCoreDebugUnitTest :app:testPreviewCoreDebugUnitTest
:app:testStableFullDebugUnitTest --max-workers=2:488+488+488=1464PASS,
80suites каждый/0fail/error/skip, SUCCESS2m34s. Source manifest114:
f15cfe181333f58170655132f3c3bd65f2d61e0e4d04f0ecd188eb8d0b3c7f09.
:app:lintStableCoreRelease :app:lintPreviewCoreRelease --max-workers=2
SUCCESS3m50s,0Error/Fatal;340/339Warnings и3Hints, прежний состав.
:app:assemblePreviewCoreRelease --max-workers=2 SUCCESS2m18s; предупреждение
Compose stack-trace mapping для AboutLibraries не препятствует сборке.

Private APK ad49f260d6fb744f9ef96d91ad07c4dabc1aaa8711604ebe3e36cf5f9cb33b1a:
com.dd3boh.outertune.preview,0.11.1/code92, apksigner/sole original cert/16KiB
zipalign PASS. DEX apkanalyzer подтвердил реальные Log.i calls в обоих изменённых
production classes и сохранённые phase markers после R8. Это static artifact
проверка, не запуск на телефоне. Независимый focused correctness/privacy review:
blockers0; Aislop Kotlin не поддерживает, фиктивный CLI score не выставлялся.
Свидетельства и rollback только private C:\Users\bage\.codex\tmp\outertune-local-20261019:
telemetry-source.txt, telemetry-only.patch, telemetry-matrix.json,
telemetry-lint.json, telemetry-apk-receipt.json, telemetry-dex-receipt.json,
telemetry-review.json. Старый установленный30b…и его receipts сохранены.

B3 НЕ DONE: speed fix не доказан. После сообщения «телефон вернул» — fresh
состояние/backup с guard owner edits, update только Preview без clear при нужде,
endpoint preparation при parallelism1, retry control10 и фазовые сопоставимые
измерения. Отдельное уведомление-вопрос после доказанного speed fix обязательно.
B4account/B5/B6/F/commit/push/release/version/tag не выполнялись. Телефон PAUSED;
после release receipt ни одного ADB/device обращения. Текущий локальный шаг
завершён без закрытия обязательной B3 device/performance приёмки.

### 2026-10-19 — новое возвращение телефона; три полных baseline на telemetry

В текущем чате владелец явно подключил и предоставил телефон для продолжения B3.
Это отменяет предыдущую PAUSED, но не разрешает B4 account writes/публикацию.
Кандидат/HEAD прежние; все114non-MD hashes и состав dirty совпали с f15cfe…3c7f09.
Повторять1464JVM/lint/build без source delta не требовалось. Fresh installed
baseline30b737…подтверждён и сохранён; затем native Preview/Stable backup:
CRC/SQLite quick_check/FK PASS. Preview table hashes совпали с последним release
snapshot, Stable — с прошлым native snapshot; owner данные не перезаписывались.
Update-r telemetry ad49…SUCCESS без clear; extracted installed hash MATCH.

Три отдельных полных сетевых загрузки одного disposable control10, по3795507bytes,
itag251/Opus152995bit/s, HIGH, parallelism1; radio flags0/1/1 и VPN не менялись.
Первый process-cold, следующие preparation-warm; перед повторами удалена только
собственная копия control10 через native «Удалить из загруженных». Это разные
preparation состояния, не три process-cold запуска. Сумма body bytes в каждом
прогоне равна DownloadManager COMPLETED bytes; повторное заполнение из кеша
не выдано за сетевой transfer. Независимый content hash/offline EOS здесь не сняты.

| Прогон | DOWNLOADING→COMPLETED | Начальный body (bytes / ms) | Конечный повторный body (bytes / ms) |
| --- | --- | --- | --- |
| 1 | 110.256s | 3342320 / 104611 | 453187 / 131 |
| 2 | 100.268s | 3080176 / 96828 | 715331 / 305 |
| 3 | 97.464s | 3031024 / 95184 | 764483 / 262 |

Медиана полной загрузки37853.6bytes/s (~37.9KB/s); начальный body ~32KB/s,
конечный2.35–3.46MB/s. Во всех трёх initial DataSpec position0/lengthUNSET;
повторный position равен фактически прочитанному, length — точному остатку.
В первом resolution4273ms (timestamp1376ms/token1299ms), firstbyte953ms;
preparation timeout60/150s сейчас не повторился. Закрытие первого transport
и новый запрос наблюдаются без native cancel; причина закрытия/HTTP response
headers новым логом не установлены. Совпадение finite range с быстрым остатком —
подтверждённое наблюдение, не доказательство причинности Range или n-transform.
Production Range/length/retry/качество не менялись; speed fix НЕ доказан.

Финальные native Preview/Stable exports CRC/quick_check/FK PASS. Preview:
2965songs/4playlists/1221members/17queues/3100queueitems,0active markers;
в song изменён только dateDownload собственного control10. Все остальные
song поля/исходные completed dates, playlist/queue и их mapping hashes сохранены;
кроме song изменён только format после нового resolution. Preview preferences
побайтно по значениям неизменны, включая HIGH/parallelism1; Stable все table
hashes неизменны. Recovery/restore не применялись; Stable APK не обновлялся.

Private evidence: outertune-phone-20261019-return2/{before-state.json,
speed-baseline-summary.json,preservation-summary.json,final-state-summary.json},
native archives/audits и raw logs. Вспомогательные CLI scripts py_compile PASS;
локальный Aislop0.18.1: только print/dispatch heuristics,0security findings,
ruff engines SKIP (не установлен); это не Kotlin/Android quality score.
Issue16прочитана через GitHub connector: OPEN/status:needs-device-check,
чужие обновления не менялись. gh CLI без auth, login/секреты не запрашивались.

B3 ACTIVE/не DONE; телефон остаётся доступен по прямому разрешению владельца,
активных downloads нет. Следующий конкретный шаг — изолировать initial finite
Range от position/cache/reconnect: реальные Media3 two-cache fixtures с production
resolver, cold/resume/finite holes,200/206, honest short206 и truncated EOF,
точными bytes и representation. До экспериментальной APK запретить false complete
при раннем EOF; затем контролируемый A/B на том же маршруте минимум3на сторону.
Не исправлять Range/length по одному быстрому tail и не объявлять B3/notification
gate закрытыми. Остальные queue/restart/concurrency/migration/provider/offline/
403rotation gates остаются открытыми; B4 WAITING_DEVICE/account permission.

### 2026-10-19 — finite Range: проверяемый эксперимент и защита EOF

Новый прямой запрос: продолжать до полной B3, телефон доступен. Гипотеза:
initial0/UNSET вызывает медленный body, finite0..length-1 устраняет его при
неизменных URL/itag/quality/route. Это ещё не установленная причинность.
План: (1) выделить прежний download-only resolver/HTTP factory без изменения
поведения; реальные two-cache/socket RED для initial finite и short206/EOF;
(2) минимальные download-only DataSpec bound + HTTP length/range validation,
defence completeness по pinned length; cold/resume/holes/200/206/cancel/точные
bytes GREEN; playback helper не менять; (3) review, app matrix/lint/minified
Preview/receipt; fresh native backup и update-r; ≥3matched full и partial cases,
порог median≥2× либо доказанное устранение slow body; (4) остальные B3 device
gates и сохранность, только затем DONE. Нет B4writes/B5/B6/F/publication.
Rollback собственных production originals: private outertune-range-20261019.

Локальный прогресс finite Range: initial10tests дали7RED на прежнем поведении:
initial/open resume Range, honest short response, mismatched ContentRange и
pinned-length false-ready. Минимальный download-only bound/HTTP read guard и
completeness pin guard дали GREEN; finite-hole EOF потребовал download-only
recordContentLength(defaultfalseдля остальных callers). Expanded14GREEN.
Дополнительные проверки дали2RED из18:206total отличается от pinned и
unknown-format partial206 принимается за целый ресурс. Исправлены передачей
pinned total через private DataSpec context, проверкой HTTP total/range/bytes;
исходный customData перед HTTP восстановлен. Position==total соответствует
Media3 legalEOF, >total отклонён.18tests GREEN39s; полная matrix/lint/Preview
release выполняются на source117 manifest1618e8d919c4d1b81a45e39f6261ae6b70471babd10d0f0b3085377c06a02540.
Общий playback helper/URL/качество/retry бюджеты не менялись. APK ещё не готова
и НЕ установлена; device baseline остаётсяad49. Fresh range-before Preview/
Stable backups CRC/quick_check/FK PASS; текущие native counts сохранены.

Source117/1618e8…matrix/release завершены:506×3=1518PASS,81suites/variant,
0failure/error/skip; оба Core lint0Error/Fatal (340/339Warnings+3Hints).
Minified Preview SUCCESS9m49s; APKafe11ebafedf53b1050e331092072e5796e3266a3d544d7d7edc183cd34abdb1,
sole original Preview signer/package/version92/16KiB alignment PASS, guard
exception strings найдены в DEX. Native update-r без clear SUCCESS, extracted
installed hash MATCH. Полный pipeline source-bound; не новая поставка/публикация.

До update стараяad49снова дала32KB/s; только свойcontrol10 остановлен native
Cancel. Download state STOPPED1/bytes409600, фактический closed transport417792bytes.
После update ручной native retry начал Range417792/3377715, передал ровно3377715
за505ms и COMPLETED3795507/3795507; resolution3802ms. Это реальное сохранение
partial cache через обновление и корректное возобновление. Пока не speed-fix
приёмка: нужны ≥3initial0/full прогона, они выполняются. Пользовательские
исходные completed не удалялись; полная финальная data/offline приёмка ещё впереди.

Три полные сетевые загрузки finite initial Range0/3795507 завершились за
1.145/1.410/1.582s против baseline110.256/100.268/97.464s; медиана100.268→1.410s,
71.11× на том же контрольном треке/VISIONOS/itag251/HIGH/parallelism1.
Каждый прогон передал ровно3795507bytes по сети; body453/542/582ms, не cache hit.
Preparation новых full-прогонов тёплая; baseline включает один холодный запуск,
но body95–104s→0.45–0.58s отдельно подтверждает устранение slow-body симптома.
Это доказательство данного маршрута/представления, не универсальная гарантия.
Отдельное notification-question отправлено; владелец ответил «Принял, продолжай B3».
Private range-speed-comparison.json; B3 целиком ещё ACTIVE, не DONE.

На этом же installedafe11…: cold process без default network, native owncontrol10
play/seekmiddle/seek98%/EOS PASS, errorNull, EOS237385ms/buffer237381ms.
Repeat и radio flags0/1/1 восстановлены, playback остановлен. Пользовательские
загрузки не удалялись. Private round2-offline-control10-result.json.

### 2026-10-20 — продолжение B3 после нового подключения телефона

Прямое сообщение владельца вновь разрешило device acceptance. Fresh installed
Previewafe11…и Stable4e8a…хеши совпали; radio flags0/1/1. Начат fresh native
Preview backup до дальнейших batch-тестов. Для destructive-edge приёмки добавлены
только androidTest fixtures: отдельные packages preview.debug и preview.debug.test,
без подмены Preview/Stable, без доступа к их данным. Сборка294tasks SUCCESS1m12s.
Изолированные Android migration/stale-index/provider tests запускаются; PASS
пока не заявлен. Release production source117 после матрицы не изменялся;
новые instrumentation files не входят в установленный release APK.

Android storage expanded6PASS: полный production migration callback использует
DownloadManagerOt/DownloadDirectoryManagerOt и native ContentResolver/file-backed
DocumentFile, точные6bytes, pending→rename→index, удаление источника только после
успеха. Interrupted copy удаляет pending, сохраняет source. Это isolated debug
package, не глобальная миграция пользовательских original3 и не тест vendor SAF.
Отдельный настоящий Binder provider query failure сохраняет прежний index и
восстанавливается после возврата provider. Первая Kotlin provider fixture не
запустилась standalone без Kotlin runtime; заменена framework-only Java fixture,
исправлен только тестовый harness, не приложение. Финальный storage run6/6PASS.

Native WebView rotation2PASS в отдельном debug package: production cipher manager
меняет окна при21090930→ec429320, использует matching config и проверяет signature/n;
invalid n требует ровно одного refresh и нового окна. JS контролируемый synthetic,
не утверждение о будущих неизвестных YouTube players. Реальный текущий release
20октября21:37:31 получил IOS body403, invalidated URL; fresh VISIONOS/itag251
resolution1628ms, finite0/3795507 и COMPLETED3795507bytes21:37:37.
Private current-live-403-chain.json; повтор одного rejected URL не зациклился.
Дополнительный real-socket Range403 regression:19tests×3variants=57PASS,
prefix17000bytes сохранён, manual retry докачивает точно; native production source
после release matrix не менялся (116manifest entries byte-identical, изменён только test).

Parallelism1: mixed preflight6completed/1active/4new;3сетевые successful и2finite
failures, peak body1. Pending batch пережил force-stop/restart без сети; native
Cancel дал2STOPPED/stopReason1, completed остались. Background return/focus/radios
PASS. Первый UI harness ошибся с retained detail search/закрытием context menu;
невалидные попытки сохранены отдельно, не засчитаны как PASS. Проверки2/3 идут.

Fresh20октября pre-test snapshot:2965songs/4playlists/1221members/17queues/3100items,
CRC/quick_check/FK PASS. По сравнению с19октября queue contents/order/shuffle и
playlists идентичны; один surrogate mapping id пересоздан при offline play,
semantics не изменились. Историческое повреждение15октября по-прежнему есть:
15original queues совпали,2заменены ownfixtures,1missing. Владелец20октября явно
разрешил восстановить original18 только через fresh guarded merged Preview backup
после тестов, сохранив остальные текущие данные. Старую rehearsal не применять;
Stable не восстанавливать. На момент этой промежуточной записи recovery ещё НЕ
применён; окончательный результат ниже.

### 2026-10-20 — B3 DONE: финальная сверка приёмки и данных

Итог: [source-bound B3 acceptance](V92_B3_RANGE_ACCEPTANCE_2026-10-20.md).
Speed proof71.112× на одном matched route принят владельцем. Текущий exactAPK:
batch1/2PASS, batch3реальный body/resolution peak3, успешные controls4/9/10,
три offline Play/seek/EOS PASS. Потеря сети при активном теле подтверждена,
но тело завершилось из буфера: строгий extra harness truncation assertion НЕ
засчитан как PASS. Отдельный реальный force-stop после first_byte сохранил442368
bytes и после cold restart докачал3353139 точно до3795507COMPLETED. Зависания,
ложная готовность и повреждение файлов не обнаружены. Live403→fresh URL→full
COMPLETED; synthetic native rotation2PASS, isolated Android storage6PASS.

Release matrix1518PASS и targeted follow-up57PASS привязаны к проверенному source.
Final121manifest43ac98168e8730c278cd831cd7aedf4b1abd97685852e9c30214239bdcfd440d:
production не менялся после build/test/lint. Final git diff check без whitespace
ошибок; Kotlin/Java не поддерживаются Aislop, score не заявлен.

Разрешённое native Preview recovery выполнено из нового guard backup. Два
post-export с cold restart и третий финальный экспорт:18original queues/3101
occurrence rows точно, все остальные fresh tables/settings (включая sqlite_sequence)
сохранены. Original3completed прежние; изменены download dates только own4/9/10,
active sentinel0. Fixture9/11ready, остальные2finite unavailable. Parallelism1,
repeat/radios0/1/1 восстановлены. Debug/test packages удалены после hash verification.

Stable не update/restore/clear. Installedhash прежний; два сегодняшних native
read-only exports совпадают по всем таблицам/settings, CRC/quick_checkOK/FK0.
Отличия от вчера (прослушивания до подключения и очередь796→6) прямо подтверждены
владельцем как его действия. Сохранено текущее состояние, не старый snapshot.
Final private checkers final-preservation-result.json и final-b3-acceptance.json
PASS; backups/raw/private logs остаются вне Git.

B3 DONE, следующий этап не начат. B4 WAITING_DEVICE/account permission;
B5/B6/F, commit/push, новая версия/tag/подписи и публикация не выполнялись.
Issue#16 остаётся OPEN до integration/delivery, старый needs-device-check снимается.

### 2026-10-21 — offline checkpoint после подтверждённого освобождения телефона

Телефон PAUSED. После release receipt и сообщения владельца «телефон забрал»
никаких ADB/devices/import phone helpers/чтения/установок не было. Все новые
проверки — локальные SDK/JVM/Room/cache и GitHub API. Stable update НЕ выполнен.

HEADffd4fd2aac24d3fc3cb0aae23e281b3a50e961b6 +10non-MD dirty/untracked files;
source-delta receipt7f512099682138ce7bce9d628f79f37686740f40d0edc4e62917a741fde3c92a.
Capture до и verify после pipeline совпали; recursive submodule identities сохранены.
Проверки одной Gradle командой, max-workers2:
`:app:testStableCoreDebugUnitTest :app:testPreviewCoreDebugUnitTest :app:testStableFullDebugUnitTest`
` :app:lintStableCoreRelease :app:lintPreviewCoreRelease :app:assemblePreviewCoreRelease`.
Итог SUCCESS7m:539tests/variant,1617PASS,0failure/error/skip, оба полных Core lint
0Error/Fatal (340/339Warnings+3Hints). Duplicate lintVital tasks SKIP после полного
lint, не засчитаны отдельным PASS. Существующие deprecated API/Compose stack mapping
и unnecessary safe-call warnings сохранены, не исправлялись как несвязанный churn.

Minified local Preview APK0269333d7e3c444613f10bc4abec698789878f67c278c796170261fb1f7452a7:
единственная исходная Preview подпись, package.preview/version92/non-debug,
16KiB alignment/CRC/B3 R8 guard strings PASS. Не установлен/не опубликован.
Private offline-build-checks.json и final-offline-xml, APK сохранена с hash в имени.
Это другой локальный source, НЕ signed CI B3 pairffd4fd2 и НЕ обычная Stable.

Новые B9/B8/B10 production changes и tests остаются dirty, commit/push не делались.
Независимый Sol scoped review: blocker findings нет; ограничения lifecycle/stress
и B10 failure-metadata/no-write записаны, не скрыты. Aislop Kotlin/Java не поддерживает;
адресный scan двух новых private Python CLI:0security/confirmed defects,2heuristic
print warnings (их JSON stdout — назначение CLI), Ruff format/lintSKIP. Не Android score.
GitHub Issues8/10/12/16/18/19 обновлены и прочитаны обратно; ни один незавершённый
device gate не закрыт, releases/assets/tag/version не изменены. Правила/notes различают
проверенное и pending; отсутствие v92 Preview не обходится заменой v91.

Текущий локальный пункт B10 ACTIVE: storage foundation GREEN, auto triggers ещё
не реализованы. Затем продолжать остальные доступные локальные подшаги по очереди;
телефон не трогать до нового явного возвращения. B3R/S0, B9/B8/B7/B4 сохраняют
свои открытые acceptance gates; глобальный F9 остаётся самым последним.

### 2026-10-21 — новое возвращение телефона, signed Stable B3 доставлена

Владелец явно снял паузу: «Продолжай с телефоном». Найден один авторизованный
телефон; свежая Stable действительно имела старый hash4e8a6435…без B3.
Текущие wifi1/mobile1/airplane0 и VPN не менялись. Перед update сохранены её
исходный подписанный APK и свежий штатный backup; CRC/quick_check/FK PASS.
Оригинальная Stable подпись совпала с подписанным CI кандидатом sourceffd4fd2.
Update-r без clear/restore/uninstall установил точный APK1b294cd0…;
извлечённый installed hash совпал. После обычного и cold launch новые native
exports совпали по всем таблицам, sqlite_sequence и settings:2983songs,
3playlists,17queues/3269occurrences. Старые snapshots не восстанавливались.

Для актуальной скорости использован тот же публичный контроль, что и в принятой
B3. Его нет в исходной Stable: через штатный импорт добавлен отдельный owned
local playlist с новым test song, без remote edits и запуска пользовательских
очередей. Native preview подтвердил1new/0existing/0invalid. Два предварительно
выбранных существующих видео дали конечный UNPLAYABLE/0bytes: это проверка
доступности, не throughput и не причина для изменения Range/retry.
Контроль10 в Stable дал3полные network transfers3795507bytes каждый:
4.167/1.515/1.335s, median1.515s; body1225/542/510ms. После force-stop процесса
ещё один full transfer4.701s/body494ms. Дисковые preparation caches сохранялись;
это cold process, не обещание полностью холодной сети/CDN.
Дополнительный native export stable-final подтвердил: каждая исходная строка
сохранена; обе queue tables/settings побайтно эквивалентны,0active sentinels.
Добавлены ровно song1/playlist1/playlist_song_map1/format1 собственного fixture.

Private evidence: outertune-device-20261021-return3/installed.json,
stable-*-audit.json, stable-final-original-preservation.json,
stable-network-03..06-result.json и stable-speed-summary.json. Цифры71× относятся
к прежнему matched route; новый результат не выдаётся за matched old-Stable A/B.
Повторные отказы выбора JSON были дефектом проверочного script: UI XML в Download
перестраивал список SAF во время клика. UI snapshots перенесены в data/local/tmp;
после исправления native import1new и затем2new в тот же owned playlist принят.
Не объявлять это production import defect. Многотрековый fresh замер завершён:
controls4/9 — full4159651/5846863bytes за2.383/2.802s, body509/862ms.
Финальный stable-multi-final:2986songs/4playlists/17queues/3269occurrences;
все исходные строки/settings/queues сохранены, добавлены только own3songs/1playlist.

### 2026-10-21 — B9 device subset и освобождение телефона

Guarded update-r установил exact local Preview0269333d…с прежней подписью.
Fresh native exports до/после update: все таблицы/settings неизменны,
2965songs/4playlists/18queues/3101occurrences. Stable не восстанавливалась.
Добавлен PlaybackSessionAcceptanceTest: isolated debug client с exact target
APK hash, explicit opt-in и owned single-song title/ID guards до transport commands.
Debug-only queries даёт видимость только Preview, release manifest не меняется.
Native r03:3PASS/0fail/0skip; UI IDLE+retained intent, реальный transient audio
focus и запрет автоматического resume после manual pause. Воспроизведение
подтверждено фактической позицией, а не анимацией/экстраполяцией dumpsys.
Harness r01 package visibility и r02 initial null UI root исправлены;
это не production regressions. B9 production code в этом прогоне не менялся.
Остаются call/Bluetooth/route/cold-network/rapid-touch проверки; телефон для них
не удерживался и новый этап B8/B7/B4 не запускался.

По новому запросу владельца сделан финальный штатный Preview backup:
19queues/3102occurrences. Все18исходных queue payloads, их точные3101maps,
relative order и settings неизменны; добавлена только B3-Control-10 single-song
queue. Остальные таблицы, кроме sqlite_sequence/queue/maps/lyrics, неизменны;
lyrics изменён только у своего control. CRC/quick_check/FK PASS,0active downloads.
Оба installed APK hashes подтверждены, радио/VPN не менялись. Owned playback
paused, Preview/debug/test packages force-stopped без clear/uninstall.
Телефон освобождён, владелец уведомлён; с этого момента никаких ADB.
Private evidence: outertune-device-20261021-return3/playback-android-r03-result.json,
preview-b9-preservation.json и phone-release-result.json. Далее B10 offline.

### 2026-10-22 — offline B10 bounded owner и source-bound checkpoint

После phone release никаких ADB/import phone helpers не выполнялось. B10 получила
AutomaticLyricsRefresh, scoped LyricsFetchLocks и защищённый refreshAutomatically;
никаких automatic download/listening triggers пока нет. Точные правила/следующий
шаг перечислены в B10. Production changes в PlayerExt/PlayerConnection/MultiQueue
из предыдущего checkpoint не менялись; новый source не выдаётся за установленный.
1665unit PASS, Preview release lint0Error/Fatal, minified Preview build и SDK
identity/alignment/CRC/B3 guards PASS. APK7e49c6eb…отдельно сохранена; installed
Stable1b294cd0…/Preview0269333d…не заменялись. Commit/push/release/version/tag не менялись.
Private Python AST8files PASS. Aislop0.18.1:0errors/0fixable,63heuristic warnings
(37CLI print,25dispatch branches,1large temporary phone harness); они относятся
к частным одноразовым evidence CLI, не production Android. CLI stdout и разные
guarded actions намеренны; broad refactor завершённого phone harness не делался.
Kotlin/Java этим scanner не поддерживаются, Android score не заявляется.
Один fresh-context Sol medium scoped review нового B10 foundation: блокирующих
correctness/security/concurrency регрессий не обнаружено. Проверены owner limits,
cancel/exception cleanup, manual/legacy guard, transactional CAS и no-write.
Reviewer не запускал телефон/сеть/повторную матрицу; ограничения in-memory cooldown,
128-key eviction и ещё не подключённых triggers явно сохранены.
Issues16/19/12 обновлены device evidence и прочитаны обратно; затем10/12 — новым
offline checkpoint. Ни один незавершённый gate не закрыт, release не менялся.

### 2026-10-22 — телефон возвращён, расширение B9 и переход к B8

Владелец явно вернул телефон для всех работ по плану. Fresh installed hashes:
Stable1b294cd0…/Preview0269333d…, wifi1/mobile1/airplane0; VPN/rotation не менялись.
Fresh native Preview backup preview-return4-before: CRC/quick_check/FK PASS,
2965songs/4playlists/19queues/3102occurrences. Все таблицы и settings совпали с
последним phone release; рабочая own single-song B3-Control-10 queue подтверждена.
Новый20-й queue не создавать: лимит19 уже заполнен, это вытеснило бы original queue.
Stable не запускалась/не обновлялась/не восстанавливалась в этом прогоне.

B9 расширена двумя native cases на exact Preview0269333d…: cold process UI Play
с пустым Player до загрузки сохранённой очереди;8быстрых UI toggles, pause stability,
disconnect/reconnect controller и UI resume. Оба PASS, actual position advancement,
0player errors, APK hashes/radios неизменны. Это5проверенных B9 cases вместе с
прежними IDLE/transient-focus/manual-pause; не доказательство звонков/Bluetooth
или холодного network stream. Source production B9 в этом прогоне не менялся.
Два предварительных отказа были test harness: guard ошибочно ожидал populated Player
до cold UI restore; широкий геометрический selector захватывал clipped list button.
Selector теперь ограничен clickable ancestor compact-player title и его2controls;
не использует guessed global coordinates. Native tests пересобраны успешно.
Settings backup navigation поддерживает фактический scroll в landscape без изменения
rotation flags. Private: outertune-device-20261022-return4/b9-cold-r03-result.json,
b9-rapid-r01-result.json и preview-return4-before-audit.json.

B8 следующий: системный MediaController.play() на пустом cold Player должен
восстановить shuffle из Room, не только загрузить заранее переставленные items.
Сначала persisted own fixture flag подтверждается отдельным native export.
Проверка one-song queue доказывает только mode, не permutation/repeated occurrences.
Предположение об invalid startIndex в metadata-only singleton не объявлять корнем:
встроенный MediaLibrarySessionImpl ограничивает его допустимым range.

### 2026-10-22 — телефон освобождён, B8 resumption local checkpoint

Native B8 RED подтверждён: после cold system MediaController.play owned track READY/
isPlaying, но Player.shuffleModeEnabled=false при сохранённом Room=true. Последний
штатный export preview-shuffle-red-after подтвердил18original queues/3101maps и
settings без изменений; изменился только owned fixture shuffle. CRC/quick_check/FK
PASS,0active downloads; Stable/Preview APK hashes и радио неизменны. Owned playback
и diagnostic processes остановлены, телефон PAUSED, владелец уведомлён. Далее ни
ADB, ни импортов phone helpers. Stable не запускалась/не обновлялась/не восстанавливалась.

Локальный QueueResumption ожидает существующую qbInit≤15s, читает актуальную live
очередь и восстанавливает mode без reshuffle. Уже загруженная новая Player selection
имеет приоритет. Review выявил реальную completion race у первого IO→Main→IO
варианта: более новый UI выбор успевал до completion и затем затирался. Behavioral
test RED→GREEN: snapshot/future completion теперь в одном Main.immediate turn.
Ожидающие callback requests отменяются перед Player teardown; cancellation test PASS.
9focused resumption tests, targeted25PASS, независимый Sol medium review после
исправления без blockers. Это не real MediaSession GREEN нового APK и не фикс всех
async persistence/init причин; они остаются следующим offline подшагом.

Frozen HEADffd4fd2…,20-file source delta SHA256
`f858c223903292830ca40853ee718186f92b96d84e0c8f9f70556cdd1b842f94`.
StableCoreDebug/PreviewCoreDebug/StableFullDebug:564tests каждый=1692PASS,
0failure/error/skip. Preview minified release build SUCCESS; release lint0Error/Fatal
(339Warning/3Hint). SDK identity/original signer/version92/non-debug,16KiB alignment,
CRC и minified B3 guards PASS. Новый local Preview SHA256
`e552844cfd7752999a67a37b362bf13fbf98c6a8a42f23d91150ff7094a17b53`
сохранён отдельно, НЕ установлен/не опубликован. Commit/push/version/tag не менялись.
Issues18/19/12 дополнены этими фактами с readback; незакрытые gates не закрывались,
release body/assets не менялись. Private: outertune-device-20261022-return4/
b8-offline-checkpoint.json, b8-completion-race-red.xml, phone-release-return4.json.

### 2026-10-22 — offline B8 persistence: отдельный воспроизведённый риск

PrivateQueueAsyncProbeTest через внешний Gradle init source set (не permanent tests,
не APK source) воспроизвёл реальный Room saveQueue при изменении того же mutable
MultiQueueObject на другом потоке. Synchronous SQL callback barrier остановил запись
после capture queue entity, перед чтением members. Получен реальный behavioral RED:
ожидались согласованные `(false,[0,1,2])`, сохранены `(false,[2,0,1])`. Transaction
защищает SQL от других SQL writes, но не Java/Kotlin object от UI mutation.
Evidence: return4/b8-persistence-torn-red.xml и b8-persistence-probe-red.log.
Это не доказательство такой гонки на телефоне и не новый фикс. Full1692PASS выше
относятся к frozen source и сохранённым b8-final-xml, а не этому внешнему RED probe.

Уточнённый безопасный следующий implementation slice B8:
1. Immutable command snapshot с owner thread до IO dispatch: entity scalars, копия
   list и каждого mutable shuffleIndex/occurrence. Одного toImmutableList недостаточно:
   getAllQueues оставляет живые MultiQueueObject/MediaMetadata references.
2. Один ordered persistence owner для entity/full-members/order-prune и final save;
   отдельно доказать delayed old write → new shuffle → drain/final → close/reopen.
   DEFAULT jobs уже запущены: clear PriorityQueue не отменяет их и не ждёт finish.
3. Shutdown должен дождаться своих принятых writes до authoritative final snapshot;
   запретить old board write после нового init. Failure не теряется detached coroutine.
   Не вводить Main↔runBlocking deadlock и не переписывать все maps на position update.
4. initQueue имеет4callers: service start, playQueue, MaxQueues setting, post-scan.
   Сериализовать overlapping init с shutdown/current generation; явный MaxQueues
   prune отличать от accidental empty restore. Это не исправлено callback patch.
5. Регрессии: repeats/permutation, metadata-only update не трогает maps, active write
   + shutdown, cancel/failure continuation, old generation, two queues/order/prune,
   full real Room close/reopen; затем scoped native acceptance с сохранностью данных.

Ruling: не встраивать частичный deep-copy фикс без ordered owner и drain: старый
отложенный snapshot иначе сможет перезаписать новый mode/final state. Этот slice
сохранён как отдельная открытая работа, не замаскирован под resumption GREEN.
Параллельно доступен независимый offline B10 shared retry slice: единый bounded owner
для nonforced UI/current/prefetch и auto; forceRefresh остаётся явным обходом cooldown.
Fresh negative cache не блокирует auto refresh на7дней, manual/legacy guard остаётся.

### 2026-10-22 — offline B10 shared retry owner

Продолжен независимый локальный slice без телефона. Fake-provider injection boundary
добавлен через internal constructor; публичный @Inject constructor оставляет ровно
прежних6providers. Тесты используют fake provider и настоящий Room, без сети.
Initial compile errors (отсутствующий constructor и ошибочный insert вместо upsert)
были test harness/scaffolding, не production RED. Затем6integration cases дали
4реальных behavioral RED: fresh negative блокировал auto lookup (0вместо1), разные
owners давали2/3requests вместо1. После общей координации дополнительный test дал
2RED: cooldown/shared failure превращался в coordinator IDLE вместо FAILED.

Теперь nonforced UI/current/prefetch и automatic используют один bounded2/128 owner
на metadata/provider key. Nonforced caller может ждать coarse outcome текущего
owner; failed outcome доступен во время cooldown, явный forceRefresh bypass сохранён.
Per-song lock/CAS остаются; cancellation освобождает entry/permit и будит waiters.
Completed owner хранит terminal/null, не вторую raw lyrics copy. Automatic больше
не блокируется7day negative TTL; защищённые manual/selected/legacy rows не трогает.
Identical positive payload не вызывает ни INSERT/UPDATE, ни timestamp churn;
integration test вооружает обе SQL abort triggers и проверяет точную старую row.

106lyrics tests PASS,0failure/error/skip. Одно промежуточное targeted command было
неполным: Windows wildcard *Lyrics* развернулся в каталог betterlyrics, фактически
прошло только9owner tests; это не106PASS. Исправленная fully qualified lyrics.*
команда проверила106tests. Unit nullable-result RED (null ошибочно становился
Indeterminate через Elvis) также исправлен и покрыт.
Независимый readonly Sol medium review без blockers. Ограничения: integration
overlap не гарантирует вход второго coroutine до release; реальное ожидание/cancel
отдельно доказывают deterministic owner unit tests. Retry проверен на coordinator
для missing row, не на phone UI/existing negative cache. Existing negative UI gate
и приоритет definitiveAbsence не менялись. Automatic download/listening triggers и
F7 batch ещё НЕ подключены; полный новый candidate checkpoint выполняется отдельно.

Финальный source-bound checkpoint этого slice:
HEADffd4fd2…,21-file delta SHA256
`14dfb0471809eec61aad62632e258106757913c914477a9b6e55d7bf4ce921df`.
StableCoreDebug/PreviewCoreDebug/StableFullDebug574×3=1722PASS,0failure/error/skip;
полная команда BUILD SUCCESSFUL5m51s. Preview minified release/lint0Error/Fatal
(339Warning/3Hint). SDK original Preview signer/package/version92/non-debug,
16KiB alignment/CRC/minified B3 guards PASS. Local APK SHA256
`3b6cb3f9bf15109fd9c1053a9e041f20fb7f7ab01b4d89e7878e75c73ad508ff`
сохранён отдельно, НЕ установлен/не опубликован. Frozen source проверен повторно
после сборки; XML сохранены в return4/b10-final-xml, receipt b10-offline-checkpoint.json.
Installed Stable/Preview не менялись после phone release. Commit/push/version/tag
не выполнялись. Issues10/18/12 дополнены B10 и отдельным B8 persistence RED с точным
readback и без закрытия gates/изменения release. Private AST6files PASS; Aislop0.18.1:
0errors/0fixable,13heuristic warnings (10CLI print/3разных guarded dispatch branches)
в private evidence scripts. Они намеренны; Kotlin/Java scanner не поддерживает,
Android score не заявляется. Следующий конкретный offline шаг — B8 ordered snapshot/
drain regression slice; B10 triggers подготовлены как независимый следующий подшаг.

### 2026-10-22 — B8 ordered writer, затем новое возвращение телефона

Продолжена работа без устройства. QueueSaveCoordinator заменяет независимые DEFAULT
jobs/PriorityQueues/5s dispatcher: один service-owned IO worker, detached snapshot
до dispatch, pending latest metadata/order + changed members с coalescing по текущим
queue IDs. Не хранит тысячи полных snapshots; burst2000updates проверен. Full members,
order/prune/delete и final metadata сохраняются одной Room transaction; metadata-only
position/order не переписывает maps (SQL abort triggers). Final deInitQueue сначала
capture на caller/Main, затем drain; onDestroy закрывает owner до Player release,
IO scope не отменяется преждевременным serviceJob.cancel. Failure сообщается и
возвращается flush, pending members сохраняются для следующего explicit retry.

First candidate имел dead-owner race при immediate dispatcher: завершённый worker
затирал worker=null своим completed Job. Новый regression дал2expected/1actual;
LAZY assignment под lock + start вне lock исправили его. Первый общий прогон этой
версии остановлен как owned test process, не выдаётся за PASS. Compile RED нового
API — scaffolding; старый реальный torn Room RED сохранён отдельно. Новый permanent
SQL-barrier test подтверждает, что изменение живого mode/position/permutation во
время SQL больше не смешивается с captured state. File-backed Room close/reopen,
повторы/current occurrence, failed combined write rollback/retry и shutdown проверены.

Readonly Sol medium review выявил2retained края: bypass-shuffle всё равно сохранял
metadata из bubbleUp перед новой permutation; full empty members оставлял старые
maps из-за saveQueue(empty). Реальные regressions дали expected0/actual1writes,
expected1/actual2writes и retained old maps. Исправлено: shuffle bubble/reindex без
публикации промежуточного metadata, затем один full snapshot; bypass не пишет,
caller завершает full save. Jump-existing shuffled path тоже сохраняет members.
Empty changed members явно удаляют старые maps. Internal QueueBoard constructor
даёт service-provider/persist boundary для настоящих transformation tests без
Unsafe/mock framework; public MusicService constructor/prefs policy прежние.
После fixes targeted32PASS,0failure/error/skip. Второй короткий review новых ctor/
bypass/empty веток без новых ошибок; не заменяет runtime/device acceptance.

Открыто отдельно: overlapping initQueue/generation и retained extension
addSongsToQueue(saveToDb=false) → setCurrQueue/bubbleUp metadata до caller full save.
Общая атомарность всех mutation paths/весь B8 не заявлены. Это не новый regression
constructor/writer; не закрывать gate по одному исправленному route.

В процессе владелец вернул телефон. Fresh return5 identity: прежние production
hashes, wifi1/mobile1/airplane0; Stable не запускалась/не обновлялась. Новый штатный
Preview backup2965songs/4playlists/19queues/3102maps: integrity/FK PASS,0active;
все table hashes и settings совпадают с последним release-return4. Own single-song
fixture последняя в очередях, shuffled=true. Не создавать20queue и не переносить
старую БД поверх текущей. Следом source-bound build/SDK gate и guarded Preview
update, затем тот же system-resumption native test, ранее давший Room=true/Player=false.

### 2026-10-22 — return5 accepted, затем offline init/revision и return6

Frozen writer source: HEADffd4fd2,25non-MD files,
digestb027e6573802384b28a8d299b71e6b124cd5e3748a49ea882a772ce9a3886aff.
589tests×3variants=1767PASS,0failure/error/skip; Preview release build SUCCESS7m33s,
lint0Error/Fatal,340Warning/3Hint. Дополнительный warning — изменившийся upstream
GradleDependency update-availability diagnostic, не обновление зависимости.
SDK original signer/package/version92/non-debug/16KiB/CRC/minified B3 guards PASS.
Preview23dfa6a807dff9377f1e7a8dcbeaae23abbe1c1198b4ba7b4209e86fb70e7b65
установлена in-place после fresh backup, rollback APK сохранён. Ни clear/uninstall/
restore, ни commit/push/version/tag/release не выполнялись.

На exact writer APK native4PASS: system MediaController.play из пустого Player
дважды в отдельных cold processes восстановил owned track и shuffle=true;
cold visible UI Play и8rapid toggles/pause/controller reconnect/resume подтвердили
фактическое продвижение позиции. System-resumption tests измеряют READY/isPlaying/
mode, не position advancement. Только1owned single-song queue, не device permutation
с повторами/reboot/call/Bluetooth. Последний native backup: ALL table hashes/settings
неизменны,18original queues/3101maps плюс own queue сохранены, integrity/FK PASS,
active downloads0. Stable hash прежний, её приложение не запускалось/не обновлялось/
не останавливалось нашими командами; её текущая БД не снималась и не откатывалась.
Owned Preview/diagnostic процессы остановлены. Затем владелец поставил phone PAUSED;
после pause не было ADB/import phone helpers до нового явного возвращения.
GitHub Issues18/19/10/12 обновлены/readback PASS без closure; notes/assets не публиковались.

Offline init/revision: accepted enqueue получает monotonic revision; flush возвращает
quiet receipt под тем же lock, failure не маскируется, closed rejection revision
не меняет. QueueInitializationCoordinator сериализует init callers через Mutex,
flush до IO Room read, commit stale read отклоняется и повторяется после yield.
Отмена/load failure/stopped service не очищают живую board. Startup/play оба lazy
forceReload=false проверяют initialized внутри Mutex; settings/postscan/downloadscan
сохраняют default forced semantics. Из playQueue убран блокирующий Main runBlocking
init, lazy init перенесён в Main queueLoadScope перед preload. Main.immediate commit
проверяет caller/service active и revision и заменяет board/qbInit одним turn,
с сохранением identity общего masterQueues. Shutdown не ждёт init Mutex.

Новый API compile RED — scaffolding. На single-read scaffold7coordinator tests
дали5runtime RED: stale revision, overlapping reload, queued startup, service stop
и cancellation после нормально вернувшегося read. После guards7GREEN. Ещё1revision
test и1real-Room blocked-writer→read test;24targeted PASS. При смене flush return type
один старый expression-body test стал non-void: исправлен явным runBlocking<Unit>,
это test-harness failure, не production regression. Readonly Sol scoped review:
новых blockers/deadlocks не найдено; runtime тесты reviewer не запускал.
Граница: это revision-validated restore, не общий generation-token rejection всех
callbacks старой board и не защита mutations без enqueue (например renameQueue).
Extension intermediate metadata остаётся отдельным retained edge. Весь B8 не DONE.

Full source-bound init gate запущен, source27files/digest
97be140bb7890dae1711bf99edb3313353d19ab53287b2688f6c49f2b2f5e312;
результат ещё не объявляется. В процессе владелец явно вернул телефон (return6).
Разрешены свежие identity/native backup; старый backup поверх новых данных не ставить.

Full init gate завершён:598tests×3variants=1794PASS,0failure/error/skip;
BUILD SUCCESSFUL7m36s, Preview release lint0Error/Fatal,340Warning/3Hint.
SDK original signer/package/version92/non-debug/16KiB/CRC/B3 guards PASS.
Immutable APK0d7958948c81ddcd554992b1a460f0c42be842f50cbcbad4ba27e2ab13efc40d
сохранён; guarded in-place Preview update PASS. Новый штатный backup после update:
changedTables=[], settings identical,19queues/3102maps, integrity/FK PASS,active0.
Stable прежняя и не запускалась/не обновлялась. Native regression нового exact APK
в работе, не объявлять прошедшим по старому checkpoint. Private evidence return4/
init-offline-checkpoint.json и return6/preview-installed.json.

Return6 native4PASS на exact Preview0d795894…:2cold system resumption mode,
cold visible UI Play и rapid/reconnect с actual position advancement. После этого
fresh native backup снова changedTables=[],settings identical,18original queues/
3101maps+own queue,integrity/FK PASS,active0. Owned процессы остановлены.
Владелец отдельно разрешил physical reboot. Изменение kernel boot ID подтвердило
реальную перезагрузку; после неё потребовалась обычная разблокировка владельцем,
PIN не запрашивался и не собирался. Production hashes/radios прежние. Первый
fresh native backup ПОСЛЕ reboot до нового Play опять matched all table hashes/
settings,owned shuffle=true. Дополнительный system-resumption test после reboot
идёт отдельно; ничего не выдавать за in-flight process death/multi-occurrence test.

Следующая безопасная база B8 после init gate:
1. renameQueue меняет board без enqueue: сначала producer/persistence regression
   на1metadata snapshot без переписывания maps и на stale-read rejection после rename.
   Затем минимальный persist fix; не утверждать, что revision уже видит эту mutation.
2. Extension addSongsToQueue(saveToDb=false) вызывает setCurrQueue/bubbleUp раньше
   caller full save. Нужен настоящий player-bound regression, без Unsafe/fake service,
   и подавление только промежуточного persistence, не потери Player обновления.
3. Старые callbacks с ссылкой на прежнюю board требуют отдельной identity/generation
   проверки. Не подменять её текущей writer revision и не делать глобальный rewrite.
4. B10 triggers остаются следующим независимым implementation slice: first positive
   upstream read для network/player-cache copy, owned work token через cap/resume,
   actual isPlaying+occurrence/repeat; существующий shared owner/Room CAS использовать,
   не подключать ShowLyrics/QUEUED/COMPLETED и не дублировать offline payload.

Return6 reboot regression PASS: resumption-r03-result.json связан с отдельным
reboot-result.json (новый boot ID) и reboot-unlocked.json. Это orchestrated real
reboot вокруг того же теста; сам Android test не выполняет reboot. Final native
backup после этого Play: changedTables=[], ALL table hashes/settings unchanged,
18original queues/3101maps+own queue,mode=true,integrity/FK PASS,active0.
Owned Preview/diagnostic процессы остановлены, Stable не останавливалась. Телефон
AVAILABLE_IDLE, не PAUSED. GitHub Issues18/12 appended/readback PASS, state прежний;
release body/assets/tag/version/source commit/push не менялись. Aislop0.18.1 проверил
private Python helpers:0errors/0fixable; warnings — намеренные CLI prints/dispatch,
ruff отсутствует, Kotlin/Java этот scanner не покрывает. Android gate — реальная
Gradle matrix/build/lint, не Aislop score. Private evidence return6; дальнейший
source требует нового checkpoint, installed acceptance не переносить на будущие edits.

### 2026-10-22 — return7, B8 rename/extension/current occurrence

Владелец оставил телефон доступным. Source HEAD прежнийffd4fd2, ветка прежняя,
dirty source сохранён. Новый fresh native Preview backup до обновления совпадает
со всеми return6 final table hashes/settings:2965songs/4playlists/19queues/3102maps,
integrity/FK PASS,active0. Stable hash прежний, приложение не запускалось/не
обновлялось. Не создавать20queue, не менять originals/remote account.

Rename: producer test expected1snapshot/actual0 и real Room stale-read test
expected2reads/actual1 дали2runtime RED. renameQueue теперь публикует metadata-only
save через общего owner, включая accepted revision для init guard. Unchanged name/
missing queue не публикуют новую revision; members/position/mode не меняются.
SQL abort triggers доказывают отсутствие map INSERT/DELETE при rename.

Internal QueueBoard boundary теперь Player-provider вместо MusicService-provider;
public MusicService constructor и PersistentQueueKey policy сохраняются. Реальный
ExoPlayer тестирует setCurrQueue и synchronous onMediaItemTransition→
setCurrQueuePosIndex без fake/Unsafe service/новой dependency. API compile RED —
scaffolding; первый отдельный запуск без ANDROID_HOME остановился до тестов и
не считается production RED. После настройки SDK реальные Player tests дали
expected1/actual3 snapshots для append/extension и ложный metadata save для bypass.
Создание очереди при max1 отдельно дало expected1/actual2 snapshots.

batchQueueSaves вокруг addQueue/addSongsToQueue откладывает capture/publish до
outermost finally. Nested publish=false подавляет callback/bubble persistence;
standalone bypass обновляет Player, но не пишет. Обычный append заранее регистрирует
full members dirty request перед Player reload, поэтому даже callback failure не
теряет принятые members; finally очищает depth/suppression до следующего rename.
Cap eviction и новый queue сохраняются одной authoritative snapshot, без пустого
промежуточного prune. Это синхронный Main batch, не новая IO очередь/таймер.

Отдельный runtime RED с повторяющимся mediaId: вставка перед текущим shuffled
occurrence дважды сдвигала shuffle index и выбирала другой repeat. Теперь shuffled
raw-list queuePos сохраняется (items добавляются в конец raw list), изменяются
только shuffled indices; unshuffled insertion сдвигает raw queuePos как раньше.
Regression проверяет object occurrence, raw index, Player index и persisted index,
а не только совпадающий songId. GREEN после минимального исправления.

Readonly Sol scoped review выявил1failure blocker: outer extension full dirty request
стоял ПОСЛЕ nested Player reload. Throwing callback оставлял mutated members без
save.2новых tests воспроизвели0writes вместо1 для нового/existing extension.
Во всех3outer branches actual target full dirty request зарегистрирован заранее;
capture остаётся в outer finally. Проверены existing self/separate child target,
standalone bypass0writes, normal callback failure и batch recovery. Followup review
согласился с исправлением по описанному delta; runtime reviewer не запускал.

Final targeted6classes48PASS,0failure/error/skip. Real ExoPlayer extension → writer
→ file-backed Room close/reopen сохраняет4occurrences, permutation/mode/title и
одну accepted revision. Новый full610×3/build/lint/SDK gate запущен; его PASS пока
не объявляется. Old-board stale callbacks и полная native multi-occurrence/in-flight
lifecycle приёмка остаются OPEN. Следом B10 triggers по прежнему контракту.

Source-bound mutation gate завершён:HEADffd4fd2 +28-file delta
12222d62afaf08964dd4b02a5a8167e0d4602095659f96255313692626cf10c6.
610tests×StableCoreDebug/PreviewCoreDebug/StableFullDebug=1830PASS,0fail/error/skip;
BUILD SUCCESSFUL8m9s, Preview release lint0Error/Fatal,340Warning/3Hint.
Original signer/package/version92/non-debug/16KiB/CRC/minified B3 guards PASS.
Immutable Previewd74f94bfa72f409f60d0b233348fdda4f4a1ac92431ece2441d5ac3975a776b8
сохранена и установлена in-place; rollback APK retained, Stable/radios unchanged.
Ни clear/uninstall/restore, ни commit/push/version/tag/release не выполнялись.
Native acceptance нового exact APK идёт отдельно; historical return6 reboot не
приписывать этой новой сборке. Private return4/mutation-offline-checkpoint.json,
return7/preview-installed.json. Цель native rename — только existing owned queue;
20queue/original-user-queue mutation не разрешены.

Следующая база B8 по адресному source trace, без изменения frozen source:
- QueueMenu/EditQueueDialog могут держать MultiQueueObject из прежнего render,
  хотя актуальная board уже восстановлена. setCurrQueue(item) сейчас загружает
  сам переданный объект и ищет его через data equality, не canonical ID; отсутствующий
  item способен попасть в Player до неудачного bubbleUp. Это конкретный candidate
  stale-reference route, пока НЕ новый воспроизведённый runtime RED.
- Первые regressions: current canonical queue shuffled=true + stale same-ID object
  shuffled=false; удалённый ID не должен загружаться/воскрешаться; новый position/
  permutation после reload не перетираются stale item. Использовать уже реальный
  Player boundary и shared masterQueues, не mock-доказательство жизненного цикла.
- Отдельно проверить old QueueBoard instance + current service callback: batch depth
  старой board не должен позволять новой board публиковать промежуточный metadata.
  Identity/generation граница остаётся OPEN; не выдавать writer revision за её замену.
- Проверенные UI add-to-queue routes возвращаются на Main после IO; AlbumMenu
  IO refetch расположен отдельно от queue mutation, поэтому совпадение строк grep
  не является доказательством off-main queue write. Не менять callers по такому guess.

Return7 native acceptance завершена на exact Previewd74f94bf…:4playback PASS
(2cold system resumption mode + cold visible Play + rapid/reconnect с actual position
advancement). Дополнительно настоящая UI rename собственной19-й queue в уникальное
test name сохранилась в fresh native backup: изменилась только её title column,
ВСЕ остальные columns/maps/tables/settings exact unchanged. После cold Preview
process restart native editor прочитал новое имя; тем же UI исходное имя возвращено.
Fresh restored backup и final after-playback backup: ALL table hashes/settings
совпадают с fresh baseline,18original queues/3101maps+own queue preserved,
integrity/FK PASS,active0. Ни20queue, ни original queue, ни remote account не менялись.
Auto lock остановил UI input guard; владелец разблокировал телефон. Timeout/lock
settings не менялись. Первые UI probes выбрали только own track selection, не queue
data; numbered clipped queue row затем найден по exact owned index/title и
intersection с наблюдаемым upper-list viewport. Original queue titles не публиковались.
Private receipts rename-persisted.json/rename-cold-start.json/rename-restored-ui.json
и native backups в return7. Extension/repeated-occurrence proof остаётся локальным
real ExoPlayer/Room, не native UI. Физический reboot не повторялся на новом APK.

Owned Preview/diagnostic процессы остановлены, Stable не останавливалась. Телефон
AVAILABLE_IDLE, не PAUSED. Issues18/12 append/readback PASS без closure; source
commit/push/release/tag/version/assets не менялись. Aislop private9Python helpers:
0errors/0fixable,11warnings (intentional CLI prints/dispatch), ruff отсутствует;
Kotlin/Java scanner не покрывает. Android gate — Gradle tests/build/lint/SDK.
Продолжение локально по stale-reference candidate; accepted source нельзя выдавать
за приёмку последующих edits.
