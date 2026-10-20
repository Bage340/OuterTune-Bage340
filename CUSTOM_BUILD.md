# Сборка OuterTune-Bage340 0.11.1 v92

Правила и installation/signing matrix: [ENGINEERING](docs/ENGINEERING.md).
Состояние кандидата: [WORK_PLAN](docs/WORK_PLAN.md). Команды ниже — процедура
для разрешённой реализации/проверки; в DOCS_ONLY сборки и CI не запускать.
GitHub канал сейчас Preview, Android packages Stable и Preview раздельные.

## Подготовка исходников

Использовать JDK 21 и Android SDK с platforms/build tools, указанными в Gradle
данного checkout. Проверить версии, рабочую ветку и существующий dirty diff.
Клонировать с submodules; существующий checkout не сбрасывать:

```text
git submodule update --init --recursive
```

`media` — обязательный submodule. Core и Full используют TagLib; Full дополнительно
использует tracked `prebuilt/ffMetadataEx-release.aar`. Не пересобирать/подменять
upstream бинарник без необходимости. Источники и обязательства лицензии:
[prebuilt README](prebuilt/README.md), [Modules](Modules.md).
Целевые ABI и buildTypes проверять в текущем `app/build.gradle.kts`.

## Проверки и варианты

На Windows использовать `.\gradlew.bat`; на других платформах `./gradlew`.
Начать с конкретных tests текущего пункта, затем проверить завершённую серию:

```text
.\gradlew.bat :innertube:test
.\gradlew.bat :app:testStableCoreDebugUnitTest :app:testPreviewCoreDebugUnitTest --max-workers=2
.\gradlew.bat :app:lintStableCoreRelease :app:lintPreviewCoreRelease --max-workers=2
.\gradlew.bat :app:assembleStableCoreRelease --max-workers=2
.\gradlew.bat :app:assemblePreviewCoreRelease --max-workers=2
```

Для затронутого Full/source-buildability отдельно:

```text
.\gradlew.bat :app:testStableFullDebugUnitTest :app:assembleStableFullRelease --max-workers=2
```

Это проверки кандидата; наличие команд не означает, что они пройдены. После
новых UI-строк: `python scripts/check_translations.py`. Перед commit: `git diff --check`.
В старых логах встречается `-DskipFormatKtlint`, но текущие проектные Gradle scripts
не подтверждают, что этот параметр управляет форматированием. Не полагаться на него
как на защиту файлов; не запускать массовый auto-format вне задачи. Проверять diff
после build/lint; review стиля остаётся обязательным. Не переименовывать
варианты по старым upstream примерам `assembleCoreDebug` / `installFullDebug`.

Outputs искать в `app/build/outputs/apk/` по фактическому variant; путь и имя
подтвердить в receipt, а не угадывать. Release варианты используют R8/resource
shrinking: проверить текущую конфигурацию и minified artifacts. Последовательные
build steps позволяют определить застрявшую фазу без параллельной перегрузки.

## Signing и проверка APK

Обычная installation identity читает ignored `keystore.properties`, Preview —
ignored `preview-keystore.properties`. Без соответствующей конфигурации сборка
может быть неподписанной и непригодной для обновления. Ключи/пароли/properties
не коммитить, не печатать и не включать в CI artifacts. Существующие keys сохранять.

Использовать SDK `apksigner verify --verbose --print-certs`, `aapt dump badging`
или доступный `apkanalyzer`, `zipalign -c -P 16 -v 4` и SHA-256 tool.
У каждой команды указывать настоящий APK path. Ожидаемые packages/version/certs
брать из единственной матрицы ENGINEERING. `apksigner` должен подтвердить проверку
и единственного ожидаемого signer. Hash — фактически вычисленное значение файла.

Публикуются только два универсальных Core APK одного проверенного source commit.
Workflow `.github/workflows/build_ot_pre_release.yml` сверять с текущим исходником:
его dirty изменения ещё требуют валидации, сам текст workflow не равен прошедшему CI.
Сохранять source/hash receipts без signing material. Full остаётся source build.

## Установка и реальные проверки

Ни одна build-команда не разрешает действия с занятым телефоном. После явного
возобновления использовать [PHONE_TEST_PLAN](docs/PHONE_TEST_PLAN.md): независимый
Preview backup, свежий Stable export, обновление точного Preview и restore только
в нём. Shared внешние файлы и Stable live data сохранить. Android может отвергнуть
same-code replacement: сохранить ошибку и данные, не менять key/code и не uninstall.
Download cache и SAF grants backup не переносит; права открыть отдельно в Preview.

Live KuGou tests включаются `OUTERTUNE_LIVE_LYRICS_TESTS=true`, Innertube —
`OUTERTUNE_LIVE_YOUTUBE_TESTS=true`. Иначе это SKIP. Реальные auth/account write
сценарии разрешать отдельно по task scope и disposable target; не запускать
непроверенный write test на пользовательской библиотеке.

## История источников

Base AsterTune: `b7f58abfd3e77b7548bee353761828cfd213a0c2`; source patches v90:
`072d8b119e6ebf210870b2447fb419a210c14a6e`. Scanner-only Stable repair использовал
`d38a7f35f3bfd26eb5cb82f7ea1a9f67bf67b424`; его Stable публикация позднее отозвана.
Исторический тег не является указателем на новый replacement source. При сборке
конкретного старого APK сначала checkout его exact commit и recursive submodules
в безопасной отдельной рабочей копии. Не подменять новым build старые доказательства.
