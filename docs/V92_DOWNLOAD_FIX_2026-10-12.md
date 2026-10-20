> **Архив / историческое свидетельство.** Этот документ описывает свою дату
> и исходники; он не задаёт нынешнюю очередь, разрешение на телефон/публикацию или
> подтверждённую готовность нового кандидата. Актуальные общие правила:
> [ENGINEERING](ENGINEERING.md); состояние и последовательность:
> [WORK_PLAN](WORK_PLAN.md). Старые Stable/Core+Full gates и параллельные планы
> заменены текущими решениями. Полезные проверки/доказательства ниже сохранены.

# v92 download failure investigation — 2026-10-12

This records the first, partial candidate. The owner subsequently reported slow
and still-failing tracks, withdrew Stable publication, and requested a dual-identity
Preview pair. The October 13 network repair is tracked in
[живом плане](WORK_PLAN.md). The earlier
Core/Full phone acceptance plan below is historical and has been superseded;
do not treat a successful first download as full acceptance of the later source.

The installed signed Stable Core scanner repair was reproduced failing to download a remote song on the Poco X3 Pro / Android 13. The user reports the same failure on all tracks. No database reset, uninstall, route change, or signing/version change is part of this repair.

Observed separately:

- Native Android VR/iOS URLs passed the one-byte validation request, then actual downloads returned HTTP 403 without progress.
- Web fallback could not decipher the current `5203c085` player: NewPipe's patterns failed and the bundled WebView configuration lacked this hash.
- DownloadUtil appended a full-file `range` query parameter after URL validation. Media3 already supplies HTTP Range from DataSpec; initial and resumed downloads should use the validated URL unchanged.

The first candidate adds only the observed player config/alias from [ZemerTeam/zemer-cipher commit a293fb91f05a405644a03982e06a280c950200b3](https://github.com/ZemerTeam/zemer-cipher/blob/a293fb91f05a405644a03982e06a280c950200b3/library/src/main/assets/player_configs.json), retains all existing entries, removes the download URL mutation, and propagates cancellation in the newly available cipher path. No runtime configuration download is introduced.

Acceptance plan:

1. Missing-player regression must fail on the old asset and pass through the production parser on the updated asset; validate all bundled parameter identifiers and aliases.
2. Run stream URL, representation pinning and PoToken unit coverage, both Stable unit suites, release lint, and both signed minified universal builds.
3. Verify package `com.dd3boh.outertune`, sole existing Stable signer, versionCode 92, versionName 0.11.1, and APK hashes.
4. On the connected phone, retry the reproduced failure, observe bytes/progress, complete a whole track beyond 1 MiB, and verify offline playback. Exercise Core and Full without resetting private data.
5. Only after device acceptance, replace both APKs in the existing Stable release and verify remote digests. Keep the historical tag unchanged.

The first candidate has not yet passed phone acceptance. A tiny GET, an anonymous desktop bot response, or a successful build does not prove full download reliability. Cache representation pins remain strict: zero cached spans do not exclude a concurrent upstream already in flight.

The initial signed build ([run 38221717364](https://github.com/Bage340/OuterTune-Bage340/actions/runs/38221717364), source `2bd68bc12a720d5512feb9226b2f18135b6d1ec4`) reached the Full packaging task, then produced no further output for approximately 42 minutes before the job's 60-minute timeout cancelled it. No final APK verification/upload or successful overall checks were recorded. The release workflow now runs the same unit suites, lint and Core/Full builds in separate sequential steps with individual time limits. A signed Core intermediate artifact permits device testing while Full builds; it does not satisfy the final publication gate.
