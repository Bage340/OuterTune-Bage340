# OuterTune-Bage340

> Development entry: [AGENTS](AGENTS.md), [engineering rules](docs/ENGINEERING.md),
> [live sequential plan](docs/WORK_PLAN.md). The latest network/playlist candidate
> is unfinished; a new signed APK pair has not been published. The planned delivery
> is one Preview prerelease containing ordinary Stable Core and isolated Preview Core.
> Local transport and playlist-concurrency gates B1/B2 passed; full download acceptance
> still requires the exact candidate on the phone. B4 local bulk-transfer regressions
> also passed; actual account and phone acceptance remains open.

[![OuterTune app icon](assets/outertune.webp)](assets/outertune.webp)

[![Latest release](https://img.shields.io/github/v/release/Bage340/OuterTune-Bage340?include_prereleases&sort=semver)](https://github.com/Bage340/OuterTune-Bage340/releases)
[![Build](https://github.com/Bage340/OuterTune-Bage340/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/Bage340/OuterTune-Bage340/actions/workflows/build.yml)
[![License](https://img.shields.io/github/license/Bage340/OuterTune-Bage340)](LICENSE)

[English](README.md) | [Русский](README_ru.md) | [日本語](README_ja.md)

An independent public fork of [OuterTune](https://github.com/OuterTune/OuterTune): an Android YouTube Music client and local music player. This fork preserves both YouTube Music and on-device playback while carrying selected fixes and compatible backports for playback, downloads, and local-library support. The app UI is multilingual.

> [!IMPORTANT]
> This repository is independent and is **not** the official OuterTune project or an official OuterTune maintainer channel. For the upstream project, history, and its own releases, see [OuterTune/OuterTune](https://github.com/OuterTune/OuterTune).

## What this fork provides

- YouTube Music browsing, streaming, playlists, account synchronization, lyrics, and optional offline downloads
- Playlist refresh preserves a nonempty local cache when the remote response is incomplete or empty without reliable confirmation; a genuinely emptied remote playlist may retain its previous cache.
- Full playlist sync/export refuses unconsumed continuation metadata whose completeness is unproven; browsing still displays available songs.
- Playback of local audio files alongside YouTube Music content
- Local-library scanning, browsing, filtering, playlist-to-library actions, JSON/CSV library and playlist transfer, and M3U8 playlist transfer
- Download queue filtering and retry handling, with the configured parallel-download limit kept conservative by default
- A bounded optional YouTube PoToken step, with independent cancellation of concurrent requests
- Stable and Preview build channels, with distinct package IDs and separate app data
- A Material 3 Android interface, multiple playback queues, Android Auto, audio effects, and multilingual resources
- Targeted reliability work and selected backports, with scope documented in this repository's history and pull requests

Feature availability can vary with device, account, network, region, provider, and build flavor. YouTube Music is unavailable in some regions; use of a proxy or VPN may be necessary where lawful and appropriate.

## Install or build

v92 uses **Preview prerelease** delivery (Android `versionCode` 92), tag
`0.11.1-v92`. Stable publication was withdrawn on October 12. The next verified
delivery will contain two universal Core APKs from the same source: the ordinary
Stable package/signature for existing user data, and the separate Preview
package/signature for isolated testing. Full remains source-buildable. The latest
network/playlist candidate and its new APK pair are not yet accepted or published;
see [the live plan](docs/WORK_PLAN.md) for actual evidence.

Use only verified assets on this repository's [Releases](https://github.com/Bage340/OuterTune-Bage340/releases)
page. Before updating, retain a backup. For realistic tests, retain an independent
Preview backup and restore a fresh ordinary Stable backup only in Preview.
Download caches and Android folder grants are not transferred. Reopen Preview
after restore and verify the package. If Android rejects a same-code replacement,
retain the error and preserve data; do not uninstall the only copy. Source commit
and APK hashes belong to each actual release, not automatically to the historical
tag archive. See [release procedure](docs/RELEASE_POLICY.md),
[build guide](CUSTOM_BUILD.md) and [phone checks](docs/PHONE_TEST_PLAN.md).

To build from source, clone this repository with submodules and use Android Studio or the Gradle wrapper:

```bash
git clone --recurse-submodules https://github.com/Bage340/OuterTune-Bage340.git
cd OuterTune-Bage340
git checkout main
git submodule update --init --recursive

# Core debug APK
./gradlew assemblePreviewCoreDebug

# Full debug APK, including the additional FFmpeg decoder package
./gradlew assemblePreviewFullDebug
```

On Windows, run `./gradlew` as `./gradlew.bat` or `gradlew.bat`. See [CONTRIBUTING.md](CONTRIBUTING.md) for prerequisites, flavor details, and contribution guidance.

## Screenshots

![Main player interface](assets/main-interface.jpg)

![Player interface](assets/player.jpg)

![YouTube Music synchronization](assets/ytm-sync.jpg)

[View the full image gallery](assets/gallery)

## Support and contributions

- Report bugs specific to this fork through this repository's [Issues](https://github.com/Bage340/OuterTune-Bage340/issues).
- Before opening a pull request, follow [CONTRIBUTING.md](CONTRIBUTING.md) and test the affected build flavor.
- See [CHANGELOG.md](CHANGELOG.md) for user-facing notes for the current iteration.
- Changes from upstream projects retain their original authorship and attribution where applicable.

## Attribution and license

OuterTune-Bage340 is derived from [OuterTune/OuterTune](https://github.com/OuterTune/OuterTune), itself a fork of [z-huang/InnerTune](https://github.com/z-huang/InnerTune). Thanks to their contributors and to the projects and libraries credited in the source tree.

This fork is distributed under the [GNU General Public License v3.0](LICENSE). The license and applicable notices in the repository apply to this fork and must be preserved when redistributing modified versions.

## Disclaimer

This project is not affiliated with, funded, authorized, endorsed by, or otherwise associated with YouTube, Google LLC, OuterTune/OuterTune, or their respective affiliates. Trademarks and other intellectual-property rights belong to their respective owners.
