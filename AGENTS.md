# OuterTune-Bage340: обязательный вход для исполнителя

Проект — публичный форк `Bage340/OuterTune-Bage340`. Сохранять YouTube Music,
локальную музыку, данные установленных пользователей, подписи, авторство и
возможность собрать исходники. Актуальные указания пользователя имеют приоритет
над проектными документами; системные и developer-инструкции остаются выше.

## Возобновление и приоритет, 2026-10-22

**Последнее распоряжение:** телефон временно забран, PAUSED. Никаких ADB/devices/
logcat/backup/import phone helpers до явного возвращения. Owned процессы были
остановлены до pause. Новый первый приоритет — подготовить Stable на базе текущей
native-accepted Previewd74f94bf… (source28files/12222d62…10c6,1830PASS,4native playback
+UI rename/cold restart/restore,all data/settings preserved). Stable key локально
отсутствует; новая commit/push permission для protected GitHub signing запрошена,
до ответа не выполнять. Без release/version/tag/Stable promotion. Установка только
после возврата, fresh Stable baseline/backup и проверки exact подписанного APK.
Новые3stale-item RED tests сохранены private return8/QueueBoardPlaybackTest-wip.kt;
для Stable candidate восстановлен exact source принятой Preview, все28hashes matched.
Не включать незавершённый stale-reference fix в Stable без нового gate.

**Новейшее продолжение после return6:** владелец оставил телефон доступным.
Активен B8 rename/extension/current occurrence slice.2rename runtime RED,
4batch/realPlayer/cap RED, shuffled repeat occurrence RED и2review failure-path
RED исправлены;48targeted и1830full matrix PASS, release build/lint/SDK PASS.
Новая Previewd74f94bf…установлена in-place, source28files/12222d62…10c6;
native4playback PASS и UI rename→cold process restart→restore PASS. Final ALL table
hashes/settings unchanged,integrity/FK PASS,18original queues/3101maps preserved,
active0. Issues18/12 readback PASS, owned phone processes stopped, AVAILABLE_IDLE.
Следующий локальный B8 — stale same-ID/deleted-ID object в setCurrQueue и old-board
callback boundary; пока candidate, не подтверждённый новый runtime RED.
Preview0d795894…/1794PASS/5native остаётся
предыдущим checkpoint, не приёмкой новых изменений. Stable/remote account/signing/
version/tag/release/commit/push не менять. Old-board callbacks остаются OPEN.

**Последнее распоряжение (return6):** владелец явно вернул телефон после offline
init/revision slice. Fresh identity прежняя Stable1b294cd0…/Preview23dfa6a8…;
новый штатный backup совпадает со всеми table hashes/settings return5,19queues/
3102maps,integrity/FK PASS,active0. Телефон доступен; старые PAUSED записи ниже —
история. Новый writer Preview23dfa6a8…
установлен с original signer;4native PASS (2cold system resumption + cold UI + rapid/
reconnect),18original queues/3101maps/settings и все таблицы сохранены. Stable не
запускалась/не обновлялась. Current25-file digestb027e657…886aff:1767unit PASS,
release build/lint/SDK PASS. Новый init/revision27-file source97be140b…e312:
24targeted и1794full matrix PASS, release build/lint/SDK PASS. Preview0d795894…
установлена in-place, fresh post-update все table hashes/settings совпадают.
Native регрессии этого exact APK5PASS:2cold resumption + cold UI + rapid/reconnect,
затем ещё resumption после разрешённого physical reboot/user unlock. Before-play
post-reboot native backup matched ALL tables/settings,mode=true. Это1owned single-song
queue и stopped-before-reboot case, не in-flight death/все permutations. Final backup:
ALL tables/settings unchanged,integrity/FK PASS,active0. Issues18/12 readback PASS,
без closure/release/push. Owned phone processes остановлены, AVAILABLE_IDLE (не PAUSED).
Следующий B8 — mutation без enqueue (rename), затем extension
saveToDb=false intermediate metadata; old-board callbacks отдельно открыты. Весь B8 не DONE.
Ниже frozen receipts — исторические snapshots, не повод повторять прежние проверки.

**Последнее распоряжение22октября:** освободить телефон и сразу продолжать без него.
Телефон освобождён, PAUSED; никаких ADB/devices/logcat/import phone helpers до
нового явного возвращения. Fresh Stable1b294cd0…/Preview0269333d…не менялись;
wifi1/mobile1/airplane0, settings и18original queues/3101maps сохранены.
B3R/S0 выполнена в проверенном охвате: signed Stable1b294cd0…
установлена, исходные строки/settings/17queues3269occurrences сохранены.
6full network transfers на3controls, control10 median1.515s/cold-process4.701s,
другие controls2.383/2.802s. Это не универсальная гарантия CDN и не новый71× A/B.
Preview0269333d…установлена без clear/restore; B9 native3PASS: UI из реального
IDLE+retained intent, transient focus resume и manual pause during focus loss.
Исходные18queues/3101occurrences/settings сохранены; добавлена1owned control queue.
Дополнительно B9 cold UI и rapid/reconnect native2PASS; всего5описанных B9 cases.
B8 на телефоне дала новый RED: Room shuffle=true, cold system MediaController.play
восстанавливает items, но Player.shuffleModeEnabled=false. Сейчас B8 offline ACTIVE:
исправление callback/Main/live queue ownership проверено локально:1692unit PASS,
Preview release build/lint0Error/Fatal, APK e552844c…НЕ установлена. Phone GREEN ещё нет.
B7/B4 по gates; B10 checkpoint сохранён, automatic triggers ещё нет.
Последующий offline B10 shared retry slice: nonforced UI/current/prefetch/auto имеют
общий bounded owner, explicit Retry bypass сохранён; automatic не ждёт7day negative
TTL. Current21-file digest14dfb047…ce921df:1722unit PASS, Preview build/lint/SDK PASS,
APK3b6cb3f9…НЕ установлен/не опубликован. B8 mutable persistence дал отдельный Room
RED (old mode/new permutation); prepared ordered snapshot/drain/generation slice
ещё НЕ исправлен. Следующий offline приоритет — этот B8 slice, затем B10 triggers.
Далее выполнять план; незакрытые device gates не выдавать за DONE.

При возобновлении21октября первым выполнен доступный этап B3R — актуальная
медленная сеть/загрузка. Не переносить старый71× на все сети. Exact installed
Stable перед новым возвращением была старой; теперь signed B3 APK1b294cd0…
установлена без clear/restore. Все таблицы/settings до/после/cold launch совпали,
17queues/3269occurrences. Preview на предыдущем mobile route дала3full median5.011s.
Причина failed CI39484840033 установлена и исправлена только в тесте.
Текущий sourceffd4fd2aac24d3fc3cb0aae23e281b3a50e961b6 в существующей рабочей ветке;
test-only исправление отмены57PASS, signed CI39577214902 SUCCESS. Пара APK
получена и проверена offline; Stable update выполнено при последнем возвращении.
Единственный разрешённый адресный Astra low анализ уже завершён;
не запускать Astra повторно или для иных работ.
После локальной части первого пункта разрешены следующие локальные этапы.
B9: воспроизведён IDLE+playWhenReady=true, минимальный фикс и24unit PASS;
локальный код ещё не входит в signed sourceffd4fd2. B8 invalid-position reset
4RED→GREEN; B7 live Media3/cache transition/cancel/resume PASS без production rewrite.
Текущая B10: storage foundation — no-op здорового одинакового текста, сохранение
хорошего кеша, transactional guard manual edit/delete. Auto triggers ещё не включены.
22октября добавлены bounded automatic owner2song lookups/128entries, manual/legacy
guard и no-write automatic fallback/recovery. Общие per-song locks освобождают
завершённые keys. Новый checkpoint16files/digest0cd6d22e…a57093c:1665unit PASS,
Preview release lint0Error/Fatal, minified APK7e49c6eb…НЕ установлена/не опубликована.
Следующий локальный шаг B10: согласовать UI/prefetch/negative retry, затем first-byte
download и actual new-listening occurrence/repeat triggers. Это offline checkpoint;
телефон был возвращён22октября, затем вновь освобождён по последнему запросу.
Текущий dirty checkpoint21октября:539×3=1617unit PASS, оба Core release lint
0Error/Fatal, minified Preview build SUCCESS; APK0269333d7e3c444613f10bc4abec698789878f67c278c796170261fb1f7452a7
проверена offline и теперь установлена. Старый source delta10files/digest7f512099…3c92a
соответствует release build; затем добавлены device test/debug manifest (не release code).
private outertune-speed-20261021/offline-build-checks.json. Не путать с signed B3 pair.
Глобальная отказоустойчивость —
последней. В Preview notes обязательно разделять проверенное и нестабильное/
непроверенное с источником и ограничениями, а не обещать готовность всего приложения.

## При начале и возобновлении работы

1. Прочитать **полностью** [правила](docs/ENGINEERING.md) и
   [живой план](docs/WORK_PLAN.md), включая ограничения, состояние и журнал проверок.
   Эти документы обязательны и в новом чате, даже если пользователь их не упомянул.
2. Проверить применимые `AGENTS.override.md` / вложенные `AGENTS.md`, текущую
   ветку, `git status --short` и `git worktree list --porcelain`. Не считать этот
   checkout автоматически последним кандидатом: незавершённый код может быть
   в указанной в плане рабочей ветке. Сохранить чужие и незакоммиченные изменения.
3. Выбрать **один** текущий пункт плана в пределах запроса. Прочитать относящиеся
   к нему процедуры из карты документов в ENGINEERING. Не выполнять архивные планы
   как текущие распоряжения. Если обязательный документ недоступен, сначала
   восстановить контекст, не начинать потенциально опасные действия по догадке.
4. По ходу работы обновлять WORK_PLAN: решения, изменения, проверенные результаты,
   риски, блокеры и следующий конкретный шаг. При завершении сверить его с кодом,
   тестами, Issues и реальными артефактами. Не отмечать отсутствующее доказательство
   как PASS и не переходить к следующему пункту с незакрытым обязательным критерием.

## Постоянные ограничения

- `versionName = 0.11.1`, `versionCode = 92`, ревизия `v92`, тег `0.11.1-v92`.
  Попытка сборки или новый коммит не открывает v93 и не перемещает исторический тег.
- Текущий режим поставки — один **Preview prerelease с двумя Core APK**:
  обычный Stable package с прежней Stable подписью и отдельный Preview package
  с прежней Preview подписью. Подробности: ENGINEERING и
  [процедура публикации](docs/RELEASE_POLICY.md). Full сохраняется для сборки из
  исходников. GitHub Stable был отозван; новая Stable-публикация требует нового
  прямого запроса владельца. Не путать канал релиза с Android package.
- Не очищать/сбрасывать данные, не делать разрушительные миграции, не менять ключи,
  не коммитить секреты, резервные копии, базы, личные медиа и диагностику.
- Телефон вновь доступен20октября: владелец явно подключил и предоставил его
  в текущем чате. Разрешена приёмка B3; при новой паузе никаких ADB/
  devices/logcat/чтения/установок/backup до явного нового возвращения.
  Установлен source117/finite Range APKafe11…без очистки, installed hash совпал.
  Matched owncontrol10:3полные сетевые загрузки, медиана100.268→1.410s,
  71.11× на данном маршруте/формате; не универсальная гарантия. Cold offline
  seek/EOS всех трёх own controls PASS. Уведомление принято владельцем.
  B3 DONE20октября: batch1/2/3, body peak3, partial restart, live403,
  isolated Android storage/cipher8PASS и финальная сохранность проверены.
  С разрешения владельца восстановлены18исходных Preview очередей/3101вхождение;
  остальные свежие данные/settings неизменны. Stable не обновлялась/не
  восстанавливалась; её сегодняшние изменения подтверждены владельцем и сохранены.
  VPN не тронут, parallelism1/radios восстановлены. Полные границы доказательств:
  docs/V92_B3_RANGE_ACCEPTANCE_2026-10-20.md. Новый запрос20октября ПОСЛЕ B3:
  собрать и установить обычный Stable package с B3 без потери данных, затем
  продолжать WORK_PLAN. Это разрешает update Stable, но не restore/clear и не
  автоматическую GitHub Stable publication. Владелец отдельно разрешил B4:
  создать отдельный тестовый YouTube Music playlist; существующие не менять.
  Сначала завершить Stable update acceptance, затем B4, B5, B6 по их gates.
  Для S0 владелец отдельно разрешил commit/push текущего проверенного кандидата
  в существующую рабочую ветку и CI-подпись прежним Stable key (локально его нет).
  Это не разрешает публикацию, новую ветку/version/tag или замену ключей.
- Запрос18октября: повторно закончить доступную локальную B3, затем начать
  локальную B4. Историческое исключение выполнено; B4 WAITING_DEVICE/account
  permission. Разрешение B4 account test получено20октября после завершения B3;
  актуальная очередь и добавленные F5/F6 определяются WORK_PLAN.
- Запрос от 2026-10-13 возобновляет локальную техническую работу B1 → B2 → B3
  по NETWORK v92. Запрос2026-10-15 разрешает продолжение device acceptance B3.
  Новые функции и публикация
  ждут своих критериев и разрешения. Текущий режим и доказательства — в WORK_PLAN.

Процедуры: [сборка](CUSTOM_BUILD.md), [вклад в проект](CONTRIBUTING.md),
[приёмка на телефоне](docs/PHONE_TEST_PLAN.md). Исторические отчёты — свидетельства
для их даты и исходников, а не подтверждение текущего кандидата.
