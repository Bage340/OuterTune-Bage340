> **Архив / историческое свидетельство.** Этот документ описывает свою дату
> и исходники; он не задаёт нынешнюю очередь, разрешение на телефон/публикацию или
> подтверждённую готовность нового кандидата. Актуальные общие правила:
> [ENGINEERING](../../ENGINEERING.md); состояние и последовательность:
> [WORK_PLAN](../../WORK_PLAN.md). Старые Stable/Core+Full gates и параллельные планы
> заменены текущими решениями. Полезные проверки/доказательства ниже сохранены.

# Stream preparation reuse and retired VR client

Phase 2 follows cipher/cancellation phase 1. The cold device baseline failed
after roughly 40 seconds with native HTTP 403 and an unsupported rotated web
player. That measures resolution failure, not sustained media throughput.

1. Retain signed-in WEB_REMIX metadata/integrity behavior. Whether metadata can
   safely omit integrity fields has not been proven, so this phase uses one
   preparation session per resolution instead of changing authentication inputs.
2. Memoize signature timestamp and PoToken outcomes, including null, across the
   existing retry loop. Store a result only after successful suspension completion;
   cancellation must escape without poisoning the session or starting another attempt.
3. Expose the real retry/preparation production seam for tests with injected
   network operations. Verify one preparation per resolution, reuse across retries,
   null reuse, cancellation, and independent sessions.
4. Remove the retired ANDROID_VR_1_65_10 entry from the default stream list while
   retaining VISIONOS, ANDROID_VR_1_43_32, web/TV/iOS fallback, exact rejected-client
   filtering, and pinned itag selection. Preserve all other request ordering.
5. Run targeted regressions and report attempt/preparation durations conservatively.
   Root owns the broader build, device measurement and review.

No transport/endpoints/timeouts/parallelism, proxy state, disk cache identity,
version, signing or release changes belong to this implementation.
