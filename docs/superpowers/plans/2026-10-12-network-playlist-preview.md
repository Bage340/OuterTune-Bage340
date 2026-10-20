> **Архив / историческое свидетельство.** Этот документ описывает свою дату
> и исходники; он не задаёт нынешнюю очередь, разрешение на телефон/публикацию или
> подтверждённую готовность нового кандидата. Актуальные общие правила:
> [ENGINEERING](../../ENGINEERING.md); состояние и последовательность:
> [WORK_PLAN](../../WORK_PLAN.md). Старые Stable/Core+Full gates и параллельные планы
> заменены текущими решениями. Полезные проверки/доказательства ниже сохранены.

# v92 network, playlist and Preview delivery repair

## Owner request and acceptance

Keep `0.11.1`, versionCode 92 and historical tag `0.11.1-v92`. Withdraw the
GitHub Stable release and maintain one Preview prerelease with exactly two
universal Core APKs: the existing Stable package/certificate for everyday use,
and the existing Preview package/certificate for isolated testing. These are
two installation identities, not two development versions. Never sign the
Preview package with the Stable key.

Investigate slow/failing remote downloads, copying a complete remote playlist
into a synchronized playlist, and the renewed local scan failure (especially
the BETA extractor). Audit all production network clients, prioritize proven
latency/reliability defects, and measure actual transfer behavior. Do not trade
away authentication, cancellation, representation consistency or data safety
for speculative parallelism.

## Execution and ownership

1. Root snapshots release/tag/signing metadata, retains verified private rollback
   APKs, withdraws only the release entry, and preserves installed Stable data.
2. Root exports a fresh normal Stable backup, retains an independent Preview
   backup, updates Preview in place and imports the fresh Stable backup there.
   SAF permissions are package-specific and must be verified separately.
3. Independent source investigations cover network transport/stream resolution,
   playlist business operations, and local scanning. Root integrates scoped
   fixes after evidence and meaningful failing regression checks.
4. Network work must separate stream-resolution latency from byte transfer,
   validate cipher outcomes, preserve proxy/session headers and cancellation,
   and avoid combining bytes from different pinned representations.
5. Playlist work must reduce serial remote round trips, validate remote edit
   acceptance, preserve acknowledged partial progress, and keep the UI
   responsive. An ambiguous remote write must not be blindly replayed.
6. Run affected native unit tests, translation audit, release lint/builds,
   package/certificate/alignment/hash checks and independent critical review.
   Test actual downloads/offline playback and scanner behavior in Preview.
7. Update issues with verified versus pending evidence; maintain source/build,
   release policy and user notes. Publish the two verified APKs only after
   source-bound checks; include exact build commit and hashes in release notes.

## Data and verification limits

Backups, cookies, signing material, logcat, media and screenshots remain private.
No destructive migration, version bump, tag movement, uninstall or data clear.
The user actively uses Stable: old snapshots must never restore over new data.
An imported backup does not transfer download caches or Android URI grants.
Remote playlist tests use an owned disposable target or read-only evidence;
do not erase or blindly retry changes to the user's playlists.

The two Core variants are a maintainer implementation choice following the
request for exactly two APKs. Existing Full source/build support is retained.
No new stable promotion is authorized by this request.
