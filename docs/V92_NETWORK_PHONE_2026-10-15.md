# NETWORK v92 — B3, 15 октября 2026

Статус на16октября: **B3 WAITING_DEVICE / phone PAUSED** по новому прямому
запросу владельца продолжать без телефона. Batch3ранее запущен, итог не проверен.
Точное продолжение: [checkpoint15октября](V92_B3_CONTINUE_2026-10-15.md).
Текущий source106/1371JVM PASS,оба Core lint0Error/Fatal;
Preview APK99fb05b5…92674c установлена и hash verified. Includes queue-ID
collision guard и numeric Range diagnostics. Source100/102 ниже — исторические
свидетельства. Точный current/remaining gates: [WORK_PLAN](WORK_PLAN.md).
Concurrency2новые3файла offline/seek/EOS GREEN; source106concurrency3 выполняется.
Обнаруженное18/3101→17/3100 изменение Preview playback queues не объявляется
сохранностью: локальный Room regression RED→GREEN, recovery native tables
подготовлен только локально, ещё не применён. Скорость unresolved.
B4–B6/F1–F4/публикация/новая версия не открыты.

## Исходный кандидат и сохранность

Установленный Preview APK повторно извлечён и проверен: SHA256
`1c2a1ba96b8883b2af2d29d17619a2d727d38ec14e8ece5f422f389248a81a32`.
Все89 dirty non-MD файлов совпали с manifest
`c133ad3e5a80704951c0633e2be9fcce874cfe0f8f799ceb65cc5bc76c1389a8`.
Повторная установка исходного кандидата не требовалась.

Свежие штатные Preview/Stable backup проверены с WAL: quick_check=ok,
foreign_key_check=0. Приватные архивы, базы, XML, APK и полные логи находятся
в `C:\Users\bage\.codex\tmp\outertune-phone-20261015`, вне Git.

После лишних BACK Preview закрылся и открылся прежний Stable task. Это ошибка
навигации исполнителя. В Stable выполнялись только навигация, пауза и изменения
отображения; загрузки, удаление и restore не запускались. Все таблицы свежего
Stable final export идентичны pre-session export по хешам, включая song,
playlist, occurrences и очередь. Настройки возвращены к исходным effective
defaults: GRID, librarySortDescending=true, playlistSortDescending=true.
Три отсутствовавших preference keys теперь явно хранят эти значения; поэтому
settings protobuf не byte-identical. UI helper теперь проверяет foreground
package перед вводом и требует новый успешный XML dump. Все XML офлайн/EOS
проверки ниже принадлежат Preview.

## Подтверждённые результаты исходной APK

| Проверка | Свидетельство | Граница |
| --- | --- | --- |
| Итог resume файла2 | В свежем штатном backup есть completed marker | Предыдущая незавершённая запись журнала больше не означает текущий DOWNLOADING |
| Cold offline файл2 | До force-stop/relaunch default network=none; PlaybackState3, error=null | Воспроизведение реально запущено без сети |
| Offline seek | middle140761ms, buffer202041ms; near-end269481ms, buffer281521ms, state3 | Декодирование середины и хвоста |
| EOS | При выключенном повторе state1, position281530ms, buffer281521ms, error=null | Достижение конца и остановка; слышимость человеком отдельно не подтверждена |
| Сеть и повтор | Радиофлаги и repeat-all возвращены к начальным значениям | Конфигурация VPN не переключалась |
| Третий контрольный файл | IOS stream отвергнут HTTP403; URL invalidated; новый WEB_REMIX itag251; COMPLETED3795507/3795507bytes | Реальная смена отвергнутого потока и целый файл, без бесконечного повторения одного URL |
| Скорость файла3 | body3795507bytes/113931ms,33314bytes/s; first byte712ms | Наблюдение на данном маршруте, не универсальная скорость и не парный baseline |

## Смешанная очередь: найденный блокер и изменение

Только в Preview штатным M3U8 import создан локальный fixture
`B3-Control-20261015`:11tracks,2existing+9new,0invalid/duplicates/unresolved.
Синхронизация с аккаунтом не включалась. До установки новой APK сохранён ещё
один штатный Preview backup; quick_check=ok/FK=0. Оригинальные A/B и чужие
завершённые файлы не удалялись.

Actual mixed menu при active+missing: «Отмена» есть, «Загрузить» нет. Assertion
по сохранённому Preview XML получил RED до изменения кода. Причина: агрегированный
getDownloadState сообщает DOWNLOADING, а меню выбирает исключительно отмену.

Изменены семь UI-файлов: общий GridMenu, PlaylistMenu, SelectionSongsMenu,
YouTubePlaylistMenu, AlbumMenu, YouTubeAlbumMenu и LocalPlaylistScreen.
Bulk menus сохраняют список состояний и дополнительно предлагают загрузку
отсутствующих элементов при наличии активных. Отмена остаётся отдельной;
вызовы используют прежний production preflight и cancelOnly=true. Старые
одиночные overload, транспорт, кеш, подписи и схема БД не менялись.

Независимый review семи UI-файлов: новых Critical/Important нет. Проверка layout
на точной menu APK выполнена:4действия видимы без наложений, actual header/menu
одновременно Download+Cancel; preflight3completed+1queued+7new без дублей. Унаследованный minor: local-only selection
может кратко показывать старое действие; callbacks отфильтруют пустой remote-набор.
Это не причина текущего отказа; отдельный рефакторинг отложен.

Воспроизведена также особенность hit area меню списка плейлистов: нажатие
по центру у правого края не открывает меню, нажатие по левой части открывает.
Перехват scrollbar — гипотеза, не доказанный root cause. В приёмке использована
работающая часть кнопки; отдельное исправление не включено.

## Локальные проверки и следующий шаг

После UI-изменения пять целевых suites/19tests прошли без failures/errors/skips.
Проба отдельного DSL unit test не скомпилировалась: LazyGridScope sealed;
новый тест удалён, зависимостей и test-only production API не добавлено.
Обязательная regression проверяет actual меню и действия на телефоне.

Первый полный Stable Core прогон:439tests,1failure — внешний watchdog500ms
в resolutionBudgetReturnsAFiniteFailureAndStopsFurtherAttempts. Не собственный
25ms budget production-операции. Обвязка получила запас5s, внутренний25ms
сохранён; добавлены assertions IOException и cause=TimeoutCancellationException.
Полный повтор menu-кандидата завершён:439×3=1317PASS, оба Core lint0errors,
minified signed APK проверена и установлена. Receipt/source/APK в checkpoint.
После новой DAO дельты отдельно получено449×3=1347PASS; её release build ещё
выполняется. Старые results автоматически на новые дельты не переносились.

Дальше: GREEN точного mixed menu/header и callbacks → P0-12/P1-04..06
при1/2/3 → P1-07..09/P2-05/06 → сопоставимые cold/warm/route измерения и
финальная сверка Stable. До закрытия критериев B3 не получает DONE.

## Checkpoint: mixed batch, новый DAO blocker и остановленный P1-07

Queue1 пережила default-network loss, HOME/возврат и force-stop/relaunch. После
cancel fresh native backup:0active markers,3initial completed dates сохранены.
Контроли1,2,4,9,10completed,3,5,6,7,8,11неcompleted; whole queue до всех конечных
outcomes не закончена. Недоступный синтетический11ещё не получил доказанный отказ.

Phone header выявил count(non-null) для sentinel0/1. Исправлены aggregate SQL
в PlaylistsDao/ArtistsDao/AlbumsDao; review дополнительно нашёл отсутствие Song/Map
наблюдения RawQuery artist/album lists. Оно добавлено, queued visibility сохранена.
10real Room tests:4expanded RED→10GREEN, включая continuous collectors0→1→0.
Свежая полная матрица1347PASS,0fail/error/skip, current100-file manifest
5992d5e51036d179e97fba5da379bd36f1eb1dd009e6b7cdf3807cd6ee6f7099.
Новая ready APK ещё не установлена: сегодняшняя menu APK не включает DAO fixes.

P1-07: synthetic1s file создан только в собственной тестовой Main папке,
native Rescan requested; missing/recovery не выполнены. Перед checkpoint Main
folder штатно Reset→ОК, Preview перезапущен. Файл не перемещён/не удалён;
cleanup marker требует fresh native backup, не выдаётся за подтверждённый PASS.

По прямому запросу владельца составлен подробный план продолжения в этом же чате.
Он включает признаки завершения запущенной сборки, точные APK/source receipts,
порядок оставшихся gates, безопасные fixtures, Stable incident и приватные пути.
B3 ACTIVE; новые функции, версия и публикация не начинались.

## После checkpoint: новая ready APK и первая сверка данных

Release pipeline SUCCESS5m14s, Core lint0errors (340/338warnings); source100 hashes
не изменились. Exact Preview APK SHA256 aa4cd8230aa394a3ec7f5cb30b899bf9071ba4f8e8bd7bba2533e395e2590de4,
cert/package/version/alignment PASS; update-r без data clear, pulled installed hash
совпал. Private receipt `ready-apk-receipt.json`, source `ready-source.txt`.

Fresh native backup до update: CRC/quick_check/FK PASS;3initial ready dates
сохранены,0active markers; synthetic control3 больше не ready и без external path.
Первый незакрытый checkpoint gate marker cleanup теперь GREEN.
Fixture header на ready APK до queue1 показывает5/11completed. Далее фактические
mixed actions/count/whole-queue проверки; общий B3 gate по-прежнему ACTIVE.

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

## Новая migration APK и качество control8

Source102manifest48021430623d8f2d82ff898da50f8e5a559b060d9fa28d01bf205ebb254dfd3c,
1356JVM PASS; оба Core lint0errors, minified releaseSUCCESS4m30s. Exact APK
 a7139a7b1de0071b69df3b771d531a94cef6e7660eeb77f19212d4a9d45f7688
проверена/обновлена/installed hash совпал. Телефон снова явно разрешён владельцем.

До update на source100offline control8 без default network: start/state3,
seek141541/273821ms, EOS283062/state1,error=null. Не cold-process scenario.
RepeatALL/radios восстановлены. Владелец слышал3s, вроде нормально, субъективно
низкий bitrate. Факт:HIGH,Opus251/48kHz/144731bit/s; полной оценки слышимости нет.
F4гибридного сохранения по bitrate записан только в backlog; владелец явно требует
сначала B/сеть. Перекодирование не трактуется как восстановление потерянного качества.

## Локальное продолжение16октября при phone pause

Installed baseline source106/APK99fb05b5…92674c frozen. Новый локальный111candidate
90916a8a…8332d63 прошёл1389JVM PASS/79suites×3,оба Core lint0Error/Fatal(340/339warnings),
minified Preview4m58s,sole expected signer/version/package/16KiB alignment.
APK a98acb36…914a0a не установлена. Atomic queue prune/update и initialized
persistence guard получили настоящие Room RED→GREEN; closed DAO/disk restore
check PASS. Recovery rehearsal private only, actual device recovery pending;
source-bound details/rollback/first action и ограничения в [WORK_PLAN](WORK_PLAN.md).
После паузы устройства не опрашивали; batch3outcome/numeric Range/speed fix
не подтверждены. B3WAITING_DEVICE, Issue16OPEN; следующих этапов нет.
