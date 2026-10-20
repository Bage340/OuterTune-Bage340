> **Архив / историческое свидетельство.** Этот документ описывает свою дату
> и исходники; он не задаёт нынешнюю очередь, разрешение на телефон/публикацию или
> подтверждённую готовность нового кандидата. Актуальные общие правила:
> [ENGINEERING](../../ENGINEERING.md); состояние и последовательность:
> [WORK_PLAN](../../WORK_PLAN.md). Старые Stable/Core+Full gates и параллельные планы
> заменены текущими решениями. Полезные проверки/доказательства ниже сохранены.

# Playlist bulk addition repair

Scope: playlist add dialog, confirmed addition coordinator, edit-playlist request/response, target membership insertion and regression tests. Preserve source full-snapshot guards, v92, channel identity and installed data.

1. Exercise production request and coordinator seams with failing tests for semantic acknowledgement and per-chunk persistence.
2. Send ordered arrays of at most 50 add-video actions. Validate STATUS_SUCCEEDED and one matching videoId/nonblank unique target setVideoId per occurrence. This is an internal cap, not an asserted server limit. Primary contract: [ytmusicapi add_playlist_items](https://github.com/sigma67/ytmusicapi/blob/main/ytmusicapi/mixins/playlists.py) and [SDK documentation](https://ytmusicapi.readthedocs.io/en/stable/reference/playlists.html#ytmusicapi.YTMusic.add_playlist_items).
3. Serialize additions to a target, commit each acknowledged chunk before sending another, retain duplicates/order and target membership identifiers. Resolve song metadata in bounded queries outside network calls/transactions.
4. Show preparation, acknowledged progress, reconciliation and cancellation. For uncertain writes or failed local commits, perform bounded read-only full target reconciliation; never automatically replay POSTs or roll back remote changes. Preserve cancellation, local-only memberships and all currently acknowledged membership identities. Refuse stale or wrong-target readback. Normal synchronization reconciles after process death; this is not a persistent resumable job.
5. Run scoped innertube and application regression suites, translation audit and compiler checks. Actual server acknowledgement, new-playlist readiness and phone behavior remain subject to disposable Preview verification.
