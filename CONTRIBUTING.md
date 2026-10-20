# Вклад в OuterTune-Bage340

Перед работой прочитать [ENGINEERING](docs/ENGINEERING.md) и текущий
[WORK_PLAN](docs/WORK_PLAN.md). Здесь contributor-процедуры, а не вторая политика
релизов или очередь. Сохранять авторство OuterTune/InnerTune и источников бэкпортов.

## Сборка и проверка

Clone с recursive submodules, JDK 21 и требуемый Android SDK:
[CUSTOM_BUILD](CUSTOM_BUILD.md). Core/Full — decoder flavors; Stable/Preview —
installation channels. Использовать реальные составные Gradle variants.
Full дополнительно содержит ffMetadataEx; TagLib доступен в обоих decoder flavors.
ABI и update checker behavior определяются текущим кодом, не устаревшей таблицей.

Перед code PR выполнить затронутые tests/build/lint и записать команды/результаты.
Для docs-only достаточно согласованности, ссылок и `git diff --check`.
При meaningful UI изменениях нужны rendered/interaction свидетельства при доступном
разрешённом устройстве; снимки не должны раскрывать личные данные. Недоступная
проверка остаётся pending, а не заменяется заявлением о PASS.

## Локализация

Upstream поддерживает [Weblate](https://hosted.weblate.org/projects/outertune/).
Для этого форка прямые исправления Android strings разрешены в рамках задачи;
новые строки добавлять во все поддерживаемые locales, проверять escaping и
placeholders, запускать `scripts/check_translations.py`. OuterTune additions
по существующему соглашению находятся в `strings-ot.xml`, InnerTune ports —
в `strings.xml`; сначала проверить размещение соседних ключей. Не дублировать ключи
между файлами и не обходить checker. Не менять неотносящиеся переводы ради порядка.

## Commit и pull request

- Один связный feature/issue на PR; заголовок и описание объясняют итоговый trigger,
  поведение, source/test evidence и ограничения. Не включать private runtime файлы.
- Префикс commit `tag: description`: `github`, `gradle`, `readme`, `fixup`, `ui`,
  `library`, `artist`, `album`, `playlist`, `songs`, `player`, `multiqueue`, `sync`,
  `downloads`, `innertube`, `lm`, `scanner`, `app`, `outertune`, `fastlane`,
  `translations`. Для новой области допустим понятный префикс; не создавать churn.
- Бэкпорт сохраняет author/attribution; если это невозможно, источник, лицензия и
  pinned upstream commit указаны в body. См. [Modules](Modules.md) и
  [prebuilt notices](prebuilt/README.md). Не переносить неизвестный бинарник/код.
- PR base проверить по реальному fork remote и целевой ветке; не применять автоматически
  upstream совет о rebase onto `dev`. Не переписывать shared history и не разрешать
  конфликт уничтожением чужих dirty changes. Многочастные зависимые commits
  обозначать `[1/2]`, `[2/2]`, если разделение действительно нужно.
- Существенная задача связана с Issue, labels/milestone и acceptance evidence.
  Device-only checks остаются открытыми до фактической проверки.

## Room schema и миграции

Новая DB version требует обоснования отдельно от Android revision. Entity,
generated schema JSON, migration и schema version должны быть согласованы в одном
cohesive commit. Проверить upgrade с предыдущей поддерживаемой схемы, сохранение
ID/likes/playlist order/local metadata и rollback при ошибке. Не использовать
destructive fallback. Конкретные invariants и Room test-helper требования в ENGINEERING.

## Перед передачей результата

Обновить WORK_PLAN и относящиеся README/CHANGELOG/notes/процедуры без дублирования
правил. Release/signing только по [RELEASE_POLICY](docs/RELEASE_POLICY.md).
Не включать новую версию, публикацию или телефонную проверку как скрытый шаг PR.
