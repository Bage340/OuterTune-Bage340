> **Архив / историческое свидетельство.** Этот документ описывает свою дату
> и исходники; он не задаёт нынешнюю очередь, разрешение на телефон/публикацию или
> подтверждённую готовность нового кандидата. Актуальные общие правила:
> [ENGINEERING](../../ENGINEERING.md); состояние и последовательность:
> [WORK_PLAN](../../WORK_PLAN.md). Старые Stable/Core+Full gates и параллельные планы
> заменены текущими решениями. Полезные проверки/доказательства ниже сохранены.

# Stream cipher performance repair, phase 1

Scope: reject failed n transforms, support direct URL fallback, recover signature
timestamp only from the observed player hash, and cancel owned JS/probe calls.
Preserve client order, endpoints, proxy configuration, timeouts, range requests,
format selection and cached representation identity.

1. Extract internal production seams while retaining existing behavior; add RED
   regressions for direct URLs, n failures, same-hash timestamp parsing and cancellation.
2. Treat absent, transformed and failed n outcomes separately. Retry JS once on
   transform failure; never return the untransformed n URL as success.
3. Share the WebView fallback between signatureCipher and direct URLs with n.
4. Parse optional positive integer sts and select it only with a fetched/cached
   observed player hash; unknown hashes have no timestamp fallback.
5. Connect coroutine cancellation to owned OkHttp calls, propagate cancellation
   through result wrappers, and log durations/outcomes without URLs or token values.
6. Run focused native tests and diff checks; root owns broader build/device review.

Acceptance: direct URLs without n need no JS/NewPipe work; NewPipe failure on a
direct URL with n uses WebView; failed signature/n work cannot silently succeed;
unknown/malformed sts does not borrow another player's timestamp; cancelled work
starts no further request. Range offsets, itag and stream headers remain intact.
Phone throughput and runtime WebView behavior require separate device evidence.
