# OuterTune 0.11.1 v92 — Preview: заметки кандидата

**Черновик, 2026-10-22.** Новая пара APK текущих сетевых/playlist исправлений ещё
не прошла весь gate и не опубликована. Этот файл не объявляет готовый релиз.
Актуальный статус: [WORK_PLAN](WORK_PLAN.md); выпуск: [RELEASE_POLICY](RELEASE_POLICY.md).

**Последний mutation checkpoint22октября (return7):**28-file source digest
12222d62afaf08964dd4b02a5a8167e0d4602095659f96255313692626cf10c6,
1830unit PASS, Preview release build/lint0Error/Fatal и SDK gates PASS.
Preview`d74f94bfa72f409f60d0b233348fdda4f4a1ac92431ece2441d5ac3975a776b8`
установлена in-place с прежней подписью/package/version92. Post-update native backup
совпал со всеми table hashes/settings, integrity/FK PASS,19queues/3102maps,active0.
48focused tests включают actual ExoPlayer callbacks и Room close/reopen:
rename сохраняется без map rewrites; append/extension/bypass/cap replacement не
публикуют промежуточные snapshots; callback failure не теряет принятые members;
вставка перед текущим shuffled repeat сохраняет именно occurrence, не просто songId.
Это локальные доказательства соответствующих routes, не готовность всего B8.
Native acceptance этого exact APK:4playback PASS и UI rename→cold process restart→
restore PASS на существующей owned queue. Fresh native backup подтвердил сохранённое
новое имя; после возврата исходного имени ВСЕ table hashes/settings снова совпали.
Original18queues/3101maps сохранены, integrity/FK PASS,active0. Extension/repeated-
occurrence scenarios остаются local real ExoPlayer/Room proof, не native UI acceptance.
Телефон AVAILABLE_IDLE, owned тесты остановлены. Issues18/12 updated/readback PASS.
Return6 physical reboot относится к предыдущему APK. Старые статусы ниже — история.
Новой публикации/push/version/tag нет. Весь B8 ещё OPEN для stale-reference/lifecycle.

**Принятый writer checkpoint22октября:** original-signed Preview
`23dfa6a807dff9377f1e7a8dcbeaae23abbe1c1198b4ba7b4209e86fb70e7b65`
установлена обычным обновлением. Source HEADffd4fd2 +25-file dirty digestb027e657…886aff,
1767unit PASS, Preview release build/lint0Error/Fatal и SDK gates PASS. Два cold
system-resumption tests больше не сбрасывают shuffle mode; cold UI Play и rapid/
reconnect также PASS с фактическим продвижением позиции. Все таблицы/preferences
Preview до/после совпали;18original queues/3101maps сохранены. Stable не запускалась
и не обновлялась этим прогоном.

**Более поздний init/revision checkpoint22октября:**27-file source digest97be140b…e312,
1794unit PASS, Preview release build/lint0Error/Fatal и SDK gates PASS. Preview
`0d7958948c81ddcd554992b1a460f0c42be842f50cbcbad4ba27e2ab13efc40d`
установлена in-place после возвращения телефона (return6); все post-update table
hashes/settings совпали, integrity/FK PASS. Native regression этого exact APK5PASS:
2cold system resumption, cold UI Play, rapid/reconnect и ещё system resumption после
разрешённого physical reboot и обычной user unlock. Post-reboot backup до Play
matched все tables/settings,shuffle=true; только1owned single-song queue при
Preview, остановленной до reboot. Не доказывает in-flight death/все permutations.
Final backup после тестов также matched все table hashes/settings; исходные18queues/
3101maps сохранены, integrity/FK PASS,active0. Телефон AVAILABLE_IDLE, owned tests
остановлены. Issues18/12 updated/readback PASS без closure/релиза.
Это serialized revision-validated restore, не гарантия от всех old-board callbacks/
mutation без enqueue, не закрытый extension/reboot gate. Исторические статусы ниже
не описывают последнюю сборку. Новой публикации/release/version/tag нет.

## Проверено / стабильно в указанном охвате

- Принятая B3 в Preview: защита неполного HTTP тела, partial resume, offline
  seek/EOS трёх controls и matched speed100.268→1.410s на одном route/format.
  Это свидетельство20октября, не гарантия всех сетей.
- Обычная Stable21октября обновлена подписанной B3 APK1b294cd0…без очистки/
  восстановления. Fresh native backups до/после/cold launch: все исходные таблицы
  и preferences сохранены. На текущей неизменённой сети три полные загрузки одного
  контроля3795507bytes:4.167/1.515/1.335s, median1.515s; cold-process повтор4.701s.
  Это актуальная проверка доставки и скорости Stable, не новый matched71× benchmark.
- Ещё два Stable controls полностью получены из сети:4159651/5846863bytes,
  2.383/2.802s. Все исходные строки/17queues/3269occurrences/settings сохранены;
  добавлен только отдельный local test playlist с3owned tracks.
- Local Preview0269333d…обновлена без очистки с сохранением всех данных.
  B9 native3PASS: Play из IDLE с retained intent, transient focus resume,
  manual pause при focus loss без самозапуска. Исходные18queues/3101occurrences
  и settings сохранены; добавлена только1owned single-song control queue.
- На той же Preview0269333d…22октября дополнительно PASS: cold process UI Play
  с восстановлением пустого Player и8быстрых UI toggles с reconnect/resume.
  Фактическое продвижение позиции проверено; всего5описанных B9 cases.
- Точные source/APK и ограничения: [B3 acceptance](V92_B3_RANGE_ACCEPTANCE_2026-10-20.md).

## Нестабильно / требует проверки / ограничения

- Новая жалоба21октября проверяется отдельно от старого matched71× результата.
  Delivery gap подтверждён старым installed hash и устранён обновлением Stable;
  её текущий контроль скачивается быстро. Это не доказывает причину каждой прежней
  задержки или доступность всех видео. Подписанный CI39577214902 SUCCESS для
  sourceffd4fd2, после test-only исправления flaky cancellation assertion.
- Пара из CI39577214902 проверена offline: исходный commit/архив/APK SHA-256,
  исходные подписи, packages/version92,16KiB alignment/non-debug и R8 B3 guards PASS.
  Stable уже установлена и прошла сохранность данных. Поздние локальные B9/B8/B10
  изменения в эту пару не входят.
- B4 live account acceptance и B5 scanner остаются открыты. Новые shuffle/Play-Pause/
  dynamic parallelism требуют дальнейшей проверки. Для Play/Pause локально доказан
  и исправлен IDLE+retained play intent (24unit PASS), но он не входит в эту подписанную
  пару; пять описанных phone cases теперь прошли на отдельной local Preview.
  Call/Bluetooth/route/cold-network и более широкий stress остаются открыты. Новые lyrics/library
  функции пока в плане. Не выдавать их за исправленные или подтверждённо стабильные.
- B8: на прежнем APK воспроизведён ещё один конкретный сброс — persisted Room
  shuffle=true, но cold system MediaController.play восстанавливает Player mode=false.
  Локальный кандидат возвращает mode из текущей initialized QueueBoard на Main,
  сохраняет live user selection и отменяет ожидающие callback requests при destroy.
  Отдельный completion-race тест воспроизвёл stale overwrite до исправления.
  Повтор той же native проверки на Preview23dfa6a8…дал2PASS. Ordered snapshot/
  persistence owner установлен и локально покрывает Room concurrency/drain/repeats/
  rollback, но это не device reboot acceptance. Init/revision, extension intermediate
  metadata, old-board callbacks и mutation без enqueue ещё отдельные gates;
  весь shuffle/lifecycle не объявляется исправленным.

На21октября опубликованного v92 Preview в GitHub нет; этот черновик не редактирует
исторический v91 release и не означает публикацию нового.

Поздний локальный checkpoint, не часть подписанной B3 пары: B9/B8 fixes и B10
storage foundation прошли1617unit tests, оба Core release lint0Error/Fatal и
minified Preview build. Локальная Preview APK SHA256
`0269333d7e3c444613f10bc4abec698789878f67c278c796170261fb1f7452a7`
проверена offline и установлена; НЕ опубликована. Auto lyrics triggers ещё не
реализованы; локальные model/Room/cache tests не доказывают reboot/live account.
Телефон освобождён и PAUSED; дальнейшая работа только offline до нового разрешения.
После освобождения добавлен ещё один offline B10 подшаг: bounded automatic refresh
owner, защита manual/legacy rows и no-write identical fallback/recovery; общий
per-song mutex больше не хранит завершённые song IDs бесконечно. Новые triggers
скачивания/прослушивания ещё не подключены. Этот более поздний source не входит
в уже установленную Preview0269333d…; её device PASS не распространяется на него.
Checkpoint22октября:555unit tests×3variants=1665PASS, Preview release lint0Error/Fatal,
minified local Preview APK SHA256
`7e49c6eb3aed0bd0db3b05ce7d3f7b83948011d2e8f8921f9aa81b36ae900142`.
SDK: прежняя Preview подпись/package/version92/non-debug,16KiB alignment/CRC и
B3 range/EOF guards PASS. Этот APK НЕ установлен/не опубликован; это не приёмка B10
на телефоне и не готовые automatic lyrics/F7 функции.

Последующий B8 checkpoint22октября: cold system resumption действительно теряет
Player shuffle mode при Room=true на установленной Preview0269333d…. Новый local
callback восстанавливает актуальный mode без reshuffle и защищает более новый UI
выбор; completion race и cancellation покрыты регрессиями.1692unit PASS, Preview
minified build/release lint0Error/Fatal, SDK identity/original signer/alignment/CRC/
B3 guards PASS. Новый local Preview SHA256
`e552844cfd7752999a67a37b362bf13fbf98c6a8a42f23d91150ff7094a17b53`
НЕ установлен/не опубликован; phone GREEN этого фикса, async persistence и reboot
остаются открытыми. Телефон вновь освобождён;18original Preview queues/3101maps и
settings сохранены. Не переносить native B9 PASS старого APK на новый source.

B8 persistence дополнительно дала отдельный offline Room RED: mutable object может
сохранить старый mode вместе с новой permutation. Подготовлен следующий ordered
snapshot/drain/init-generation slice; он ещё НЕ исправлен. B10 shared retry owner
локально объединяет nonforced UI/current/prefetch/automatic, сохраняет explicit Retry,
manual/legacy/CAS protection и no-write одинакового текста.106lyrics tests PASS,
readonly review без blockers; это не готовые automatic triggers, F7 или phone UI PASS.

Последний общий checkpoint:574unit tests×3variants=1722PASS, Preview minified build/
release lint0Error/Fatal, original signer/package/version92/alignment/CRC/B3 guards
PASS. Новый local Preview SHA256
`3b6cb3f9bf15109fd9c1053a9e041f20fb7f7ab01b4d89e7878e75c73ad508ff`
НЕ установлен/не опубликован. B8 persistence RED и device acceptance остаются
открытыми; источники/приоритет и подготовленные дальнейшие шаги — в WORK_PLAN.

## Планируемый результат кандидата

- Существующая installation identity Stable сохраняет библиотеку пользователя;
  отдельная Preview installation identity предназначена для тестов рядом с ней.
- Download-only конечный Range ограничен длиной закреплённого формата; неверный
  Content-Range, короткий ответ и преждевременный EOF не считаются целой загрузкой.
  На одном контрольном маршруте/формате три полные сетевые загрузки дали медиану
  100.268→1.410s, около71×. Это не гарантия для всех треков/сетей. Проверены точные
  bytes и offline seek/EOS трёх файлов. B3 завершена20октября: partial restart,
  batch1–3/peak3, live403 и isolated Android storage/cipher проверены.
  Полные границы: [B3 acceptance](V92_B3_RANGE_ACCEPTANCE_2026-10-20.md).
- Очереди воспроизведения получили защиту от совпадения ID, атомарное сохранение
  изменений и guard от очистки до завершения инициализации. Локальные Room
  регрессии проверяют отказ/откат и порядок повторов. С разрешения владельца
  восстановлены18исходных Preview очередей/3101вхождение из заново собранной
  свежей копии; native exports до/после cold restart подтверждают точные очереди
  и сохранность остальных текущих данных/settings. Stable не обновлялась и не
  восстанавливалась; сегодняшние изменения владельца сохранены.
- Bulk addition сохраняет подтверждённые порции, показывает progress/cancel и
  проверяет членство. No-replay/shared-target прошли локальные socket/Room проверки
  и review (B1/B2); телефонная приёмка всей операции ещё не выполнена.
- Локальная B4 дополнительно проверяет актуальное право редактирования цели и
  полноту/идентичность вхождений источника до записи. Повторные треки с разными
  setVideoId сохраняются. Экран списка отвергает неполную страницу/повтор токена
  и выполняет запросы продолжения последовательно. Проверки с Room/loopback
  не заменяют приёмку настоящего аккаунта, нового playlist и перезапуска Preview.
- Подготовка stream URL получила общий budget и owned cancellation синхронного
  extractor; account credentials не пересылаются на чужой origin. Локальные
  регрессии воспроизвели оба дефекта до исправления. Ускорение optional preparation
  измерено на synthetic fixture; отдельный finite Range speed result приведён выше.
- Повторный BETA local scan сценарий требует проверки в правильном package;
  не добавлять в release claims новый фикс без доказанной причины.

## Заполнить только после проверенной сборки

| Поле | Требуемое свидетельство |
| --- | --- |
| Source подписанной B3 пары | `ffd4fd2aac24d3fc3cb0aae23e281b3a50e961b6`, CI39577214902 SUCCESS; не текущий dirty B9/B8/B10 |
| Ordinary APK | `OuterTune-Bage340-0.11.1-v92-stable-core.apk`, SHA256 `1b294cd060d0ee4cb3f6e017ead8135380834971d269415a9fbd611da3c80feb`, original Stable cert |
| Test APK | `OuterTune-Bage340-0.11.1-v92-preview.apk`, SHA256 `2d542b81b8faa3d9e3333306f81c9dac8e9acf6b3865fe983505aa49f789ab4f`, original Preview cert |
| Проверки | Реальные commands/results и phone cases, отдельно SKIP/limits |

Не подставлять hashes или source старого scanner APK. Full остаётся source-buildable
и третьим asset не предлагается. GitHub Stable отозван; это один Preview prerelease
без повышения v92. Перед обновлением сохранить штатную резервную копию. Реалистичные
тесты выполняются в Preview на свежей копии Stable с независимым Preview backup;
данные/SAF/cache не переносятся автоматически.
