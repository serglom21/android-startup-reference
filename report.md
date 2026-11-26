Trace ids and span ids from the measurement project are omitted in this copy.

# Measured results

Device: arm64 emulator, API 36 (`sdk_gphone64_arm64`). Build: debug, R8 off, `fileIoOff`, sentry-android 8.59.0, Gradle plugin 6.24.0. Ten cold starts per case (`am force-stop` between runs). Same APK for S, R, R_UNBOUND, and F. The mode is a file written before process start.

`N = 40` pre-path requests and `K = 48` hang/twin pairs, both in `TrafficConfig`. Child arithmetic aimed at case S: 40 burst + 36 post-path (2/s from about 2.5 s to 20 s) + 48 hangs + 48 twins + 4 non-HTTP spans = 176.

p50 for 10 values is the average of the 5th and 6th sorted values. Durations are seconds. Envelope size is the serialized envelope in bytes. `tx_bytes` is the transaction JSON only. Status counts for `http.client` are taken in `beforeSendTransaction` unless a row says the stored trace.

The runnable modes are now `before`, `after`, and `control_single_listener` (see `README.md`). In the sections below, `dupListener` is `before`, `dupListenerR` is `after`, and `singleListener` is `control_single_listener`. `R_UNBOUND`, `F`, and the N=40/K=48 workload are not in the app; each has a one-line note in `extras/`. Trace ids were read back from the Sentry project the DSN pointed at for that run. One trace id per case is the run sitting on the p50 of `ui.load` duration.

## Verdict for S

**reproduced.**

`ui.load` matches the signature inside the stated tolerances, on all 10 runs, and the same APK with no `app.startup` is what produces that signature. R and R_UNBOUND were run after this.

| Target | Measured (min / p50 / max) |
| --- | --- |
| `ui.load` about 30.5 s, tolerance 23–38 s, status `deadline_exceeded` | 30.447 / 30.474 / 30.505, status `deadline_exceeded` on 10/10 |
| about 177 children, tolerance 133–221, almost all `http.client` | 176 / 176 / 176 children, 172 `http.client` |
| `http.client` hangs end at the deadline with `deadline_exceeded`; each has a twin of 0.4–0.8 s | 48 `deadline_exceeded` and 124 `ok` on every run. Hang end offsets equal the transaction end. Twin durations 0.518–0.765 s |
| `ui.load.full_display` about 2.55 s, ±25% (1.91–3.19) | 2.501 / 2.504 / 2.507 |
| `ui.load.initial_display` about 0.9 s (no numeric tolerance was given) | 0.766 / 0.798 / 0.835 |
| `activity.load` onCreate about 100 ms, onStart about 30 ms | onCreate 101.0 / 101.8 / 103.7. onStart 30.8 / 32.6 / 57.1 (the 57.1 ms value is run 7; the other nine are 30.8–35 ms) |
| extended app start ends with full display | `app.start` duration 2.501 / 2.504 / 2.508, extended-span end 2.501 / 2.503 / 2.508, status `ok` |
| 3 spans named `critical_path.step`, children of the extended span | 3 on every run, parent span id equals the extended span. The stored trace shows them under `app.start.extended` |

Trace: `omitted` (run 4, `ui.load` 30.481 s). Stored span total 187: `ui.load` plus 176 children, and `app.start` plus 9 children. `http.client` in that trace: 124 `ok`, 48 `deadline_exceeded`.

## Question

With TTFD on, a custom `app.startup` transaction bound to the scope ends `ui.load` at `reportFullyDisplayed()` while the hang calls are still in flight.

On R, `ui.load` duration equals `full_display` (p50 2.503 s), status `ok`, and it has 0 `http.client` children. The 48 hang calls are children of `app.startup`. On S, the same traffic and the same APK, with no `app.startup`, `ui.load` runs to the deadline (p50 30.474 s, `deadline_exceeded`, 172 `http.client` children). On R_UNBOUND the same `app.startup` is started with `isBindToScope = false`, and `ui.load` still runs to the deadline (p50 30.478 s, 172 `http.client` children).

## Case R

`ui.load` ends at full display. The HTTP spans are on `app.startup`.

| | min | p50 | max |
| --- | --- | --- | --- |
| `ui.load` duration, status `ok` | 2.502 | 2.503 | 2.504 |
| `ui.load` children / `http.client` | 4 / 0 | 4 / 0 | 4 / 0 |
| `ui.load.full_display` | 2.502 | 2.503 | 2.504 |
| `ui.load.initial_display` | 0.764 | 0.803 | 0.885 |
| onCreate / onStart (ms) | 100.8 / 30.6 | 102.3 / 32.5 | 103.6 / 35.1 |
| `ui.load` envelope / tx JSON | 39374 / 38201 | 39375 / 38202 | 39375 / 38202 |
| `app.startup` duration, status `ok` | 2.054 | 2.090 | 2.131 |
| `app.startup` children, all `http.client` | 136 | 136 | 136 |
| `app.startup` envelope / tx JSON | 125898 / 124724 | 126610 / 125436 | 127287 / 126113 |
| `app.start` duration, status `ok` | 2.599 | 2.603 | 2.621 |
| extended-span end | 2.599 | 2.602 | 2.620 |
| `app.start` children / `critical_path.step` | 9 / 3 | 9 / 3 | 9 / 3 |
| `app.start` envelope | 40493 | 40496 | 40496 |

`app.startup` HTTP status at `beforeSendTransaction`: `ok` 88, null status 48, on every run. The 48 are `/hang/`. Their end timestamp is null at that callback (`hang_end` logged as `none`). The 88 are 40 `/burst/` plus 48 `/twin/`. Twin durations 0.521–0.833 s. One run (run 1) has a twin of 0.833 s, which is past 0.8 s. The other nine max out between 0.613 and 0.766 s.

`REF_WONT_BE_BOUND` once per run: `Transaction 'PathActivity' won't be bound to the Scope since there's one already in there.`

Post-path: `REF_POST_PATH issued=36` on every run. `after=0` on `ui.load` and on `app.startup`. The log contains no other transaction. Those 36 requests do not appear on a sent transaction.

`app.start` ends about 0.10 s after `full_display`. `finishExtendedAppStart()` runs after `startupTx.finish()`.

Trace: `omitted` (run 4, `ui.load` 2.503 s). Stored span total 152. In the trace tree, `App Startup` is a child of `app.start.extended`, and the `http.client` spans are children of `App Startup`. `PathActivity` has `ui.load.full_display`, `ui.load.initial_display`, and the two `activity.load` spans.

A stored hang from that trace (`omitted`, `GET /hang/0`) has duration 1766 ms and no status field on the span detail (shown as unknown). A status aggregate on the same trace returned `ok` 88 and `deadline_exceeded` 48. 1766 ms is the time from that request until `app.startup` finished. It is shorter than the 30 s transaction deadline and shorter than the 60 s client read timeout.

## Case R_UNBOUND

`ui.load` matches S. `app.startup` finishes with no children.

| | min | p50 | max |
| --- | --- | --- | --- |
| `ui.load` duration, status `deadline_exceeded` | 30.457 | 30.478 | 30.518 |
| `ui.load` children / `http.client` | 176 / 172 | 176 / 172 | 176 / 172 |
| `http.client` status | `ok` 124, `deadline_exceeded` 48 on every run | | |
| `ui.load.full_display` | 2.501 | 2.503 | 2.508 |
| `ui.load.initial_display` | 0.768 | 0.801 | 0.828 |
| onCreate / onStart (ms) | 100.9 / 31.1 | 101.7 / 32.0 | 102.9 / 32.9 |
| `ui.load` envelope / tx JSON | 165669 / 164495 | 165924 / 164750 | 166688 / 165514 |
| `app.startup` duration, status `ok`, children | 2.056, 0 | 2.084, 0 | 2.116, 0 |
| `app.startup` envelope / tx JSON | 36361 / 35188 | 36363 / 35190 | 36363 / 35190 |
| `app.start` duration / extended end | 2.555 / 2.555 | 2.559 / 2.559 | 2.598 / 2.598 |
| `app.start` children / `critical_path.step` | 9 / 3 | 9 / 3 | 9 / 3 |
| `app.start` envelope | 40500 | 40504 | 40504 |

`REF_WONT_BE_BOUND` count is 0 on every run. Post-path `issued=36`, and all 36 are `http.client` children of `ui.load` (`after=36`). Twin durations 0.519–0.728 s.

Trace: `omitted` (run 8, `ui.load` 30.476 s). Stored span total 188. `PathActivity` carries the HTTP spans. `App Startup` is a child of `app.start.extended` and has no HTTP children.

## Side by side (p50)

| | S | R | R_UNBOUND |
| --- | --- | --- | --- |
| `ui.load` | 30.474 s, `deadline_exceeded`, 176 children, 172 `http.client` | 2.503 s, `ok`, 4 children, 0 `http.client` | 30.478 s, `deadline_exceeded`, 176 children, 172 `http.client` |
| `http.client` by status | 124 `ok`, 48 `deadline_exceeded` | none on `ui.load`. On `app.startup`: 88 `ok`, 48 null at send | 124 `ok`, 48 `deadline_exceeded` |
| `app.startup` | absent | 2.090 s, `ok`, 136 children | 2.084 s, `ok`, 0 children |
| `full_display` | 2.504 s | 2.503 s | 2.503 s |
| `app.start` | 2.504 s, `ok`, 9 children | 2.603 s, `ok`, 9 children | 2.559 s, `ok`, 9 children |
| "won't be bound" | 0 | 1 | 0 |
| post-path requests | 36 on `ui.load` | 36 issued, on no sent transaction | 36 on `ui.load` |
| `ui.load` envelope | 165812 bytes | 39375 bytes | 165924 bytes |

## Assumptions and tweaks

Every one of these was chosen because the source fingerprint did not specify it, or because a smoke run missed a stated band. None of them were changed after the 10-run S set.

| Choice | Why | Could it change the result |
| --- | --- | --- |
| `tracesSampleRate = 1.0` | Unknown in the fingerprint. Assumed so every run is sent | Sampling. A lower rate would drop runs, not change a sent transaction's deadline |
| Gradle plugin 6.24.0 | Version was unknown. Guessed. Its catalog pins SDK 8.61.0; the app forces 8.59.0 | Instrumentation bytecode. The running listener class is recorded below |
| `isDebug = true` | The "won't be bound" line is DEBUG. Assumed so the line can be counted | Log overhead. Unlikely to move a 30 s deadline |
| Session replay sample rates 0 | Unspecified. A non-zero default would add a replay payload | Envelope size |
| Auto session tracking left on | SDK default. Session envelopes are separate from the transaction envelopes above | Envelope count, not `ui.load` |
| `retryOnConnectionFailure = false` | OkHttp's default is true. A retry would add another span | Child count |
| Dispatcher `maxRequests` and `maxRequestsPerHost` = 256 | Default per host is 5, so localhost queued the pairs and the twin was not in flight with the hang | Twin duration and how many spans are open at the deadline |
| HTTP/2 prior knowledge | An HTTP/1 smoke measured twin durations up to 2.02 s. After this change a smoke measured 0.53–0.70 s | Protocol and connection count. The open-span mechanism does not depend on it |
| Server delay 500 ms | The trace gives the client duration band, not the server delay | Twin duration leaves 0.4–0.8 s if the emulator stalls |
| `N = 40`, `K = 48` | Chosen so S lands near 177. The 10-run set measured 176. Not changed after that | This is the child-count knob |
| First-frame hold 600 ms | 900 ms from process start measured `initial_display` at 1.19 s. 600 ms measured 0.80–0.83 s on the next smokes | `initial_display` only |
| Mode file, plus a launch extra that is only checked | The extra is not visible in `Application.onCreate`, and R starts `app.startup` there. No `REF_MODE_MISMATCH` in these 40 runs | None while the file and the extra name the same mode |
| OkHttp event listener | Assumed "interceptor only". The running client reported `io.sentry.okhttp.SentryOkHttpEventListener`. Left as the plugin default. `http` count equals calls, so it did not double the children | One span per call was observed |
| DataStore, 6 read/write pairs | Count was not specified. Nice-to-match | File spans only when `FILE_IO` is on |
| Fragment integration with breadcrumbs on, tracing off | Tracing off was specified. Breadcrumbs were not; the SDK's own install turns them on | Breadcrumb volume, not the deadline |
| Navigation integration absent, user-interaction tracing off | Both unknown. Left off. Logged `navigation=false`, `userInteraction=false` | Extra spans if an app turns them on |
| Debug, minify off | Build type was unknown | R8 and release timing |
| `deadlineTimeout` on the custom `app.startup` only, 30 s | That value is in the R snippet. It is not set on `SentryOptions`. Logged defaults on options: deadline 30000, idle 3000, maxSpans 1000 | The custom transaction's own deadline. R finishes it at about 2.1 s |
| Pairs are two `enqueue()` calls back to back on one background thread | Starting one thread per call on the main thread delayed the first frame | The two calls are not always in the same millisecond. S start-gap p50 3.8 ms, max 63.0 ms |

## F, kept separate

F was S, then `scope.transaction.forceFinish(SpanStatus.OK, false, null)` when the scope transaction's operation was `ui.load`. That call was in `StartupRefApp` when these runs were taken and has since been removed. It is not part of the before / after comparison.

`REF_FORCE_FINISH op=ui.load` on 10/10. `REF_WONT_BE_BOUND` count 0. No `app.startup`.

| | min | p50 | max |
| --- | --- | --- | --- |
| `ui.load` duration, status `ok` | 2.501 | 2.504 | 2.507 |
| `ui.load` children / `http.client` | 140 / 136 | 140 / 136 | 140 / 136 |
| `http.client` status | `ok` 136 on every run, including the 48 hangs | | |
| hang end offset | 2.500 | 2.503 | 2.508 |
| `full_display` / `initial_display` | 2.501 / 0.767 | 2.503 / 0.787 | 2.507 / 0.817 |
| onCreate / onStart (ms) | 101.0 / 31.1 | 102.3 / 32.1 | 103.1 / 33.0 |
| `ui.load` envelope / tx JSON | 133927 / 132753 | 134821 / 133648 | 138053 / 136879 |
| `app.start` duration / extended end | 2.602 / 2.602 | 2.606 / 2.605 | 2.610 / 2.611 |
| post-path | `issued=36`, `after=0` on `ui.load`, no other transaction | | |

The 136 `http.client` spans are 40 burst + 48 hangs + 48 twins. `forceFinish` closed the hangs with status `ok` and an end at the same moment as `ui.load`. The stored trace agrees: 136 `http.client`, all status `ok`.

Trace: `omitted` (run 3, `ui.load` 2.504 s). Stored span total 151.

## FILE_IO, size comparison

Same device, debug, `fileIoOn` (`-PfileIo=true`). `REF_OPTIONS` logs `fileIo=true`. Ten cold starts of S and ten of R. `N` and `K` were not changed. HTTP child counts are the same as `fileIoOff`. The extra children are `file.read`, parented to whichever transaction is bound: `ui.load` in S, `app.startup` in R.

The first S pass lost runs 3, 4, and 5: the emulator stalled (about 29 minutes between run 5 and run 6) and those three logs contain `app.start` only. They were rerun with the logcat wait raised from 75 s to 100 s. The table uses the 10 logs that contain `REF_DONE`. R was started with the 100 s wait and all 10 completed on the first pass. That wait is a harness change. The app was not rebuilt between the failed pass and the rerun.

| | fileIoOff envelope p50 | fileIoOn envelope p50 | children |
| --- | --- | --- | --- |
| S `ui.load` | 165812 bytes | 169997 bytes | 176, all runs / 184 or 185 (p50 184.5). `http.client` stays 172 |
| S `app.start` | 40496 | 40552 | 9 / 9 |
| R `ui.load` | 39375 | 39441 | 4 / 4 |
| R `app.startup` | 126610 | 130025 | 136 / 144. `http.client` stays 136 (`ok` 88, null status 48 at send) |
| R `app.start` | 40496 | 40562 | 9 / 9 |

R `ui.load` still ends at full display: duration p50 2.504 s, status `ok`. `REF_WONT_BE_BOUND` once per R run.

Stored traces: S `omitted` (`ui.load` 30.491 s, 184 children) has 8 `file.read` spans on `PathActivity`. S `omitted` (185 children) has those 8 `file.read` spans plus 1 `file.write`. R `omitted` (`ui.load` 2.504 s) has 8 `file.read` spans on `App Startup`. The read descriptions are DataStore `preferences_pb` files.

## API 34

Same `fileIoOff` debug APK, arm64 emulator, API 34. Nine cold starts of S. A tenth capture is not in the set: after the ninth run, further starts on that emulator logged the Path at 5.4 s, 5.8 s, and once at 41.6 s, and did not log a `ui.load` transaction. p50 below is the 5th of 9 sorted values.

| | min | p50 | max |
| --- | --- | --- | --- |
| `ui.load` duration, status `deadline_exceeded` on 9/9 | 30.227 | 30.275 | 30.897 |
| children / `http.client` | 174 / 170 | 176 / 172 | 176 / 172 |
| `full_display` | 2.502 | 2.505 | 2.510 |
| `initial_display` | 0.790 | 0.830 | 1.551 |
| onCreate / onStart (ms) | 100.5 / 32.2 | 101.2 / 32.8 | 235.2 / 71.1 |
| `app.start` duration | 2.502 | 2.506 | 2.511 |
| `ui.load` envelope | 162730 | 165472 | 167295 |

Eight runs have 176 children, 172 `http.client`, status split `ok` 124 and `deadline_exceeded` 48, and 36 post-path requests. The first run after install is the max on duration, `initial_display` (1.551 s), and onStart (71.1 ms): 174 children, 170 `http.client` (`ok` 122, `deadline_exceeded` 48), 34 post-path requests, and a twin of 1.188 s. Run 4 onCreate is 235.2 ms. Run 7 and run 9 each have a twin above 0.8 s (0.850 s and 0.816 s). `app.start` envelope is 21152 bytes on the first run and 40429 bytes on the other eight.

Trace: `omitted` (run 9, `ui.load` 30.275 s). Stored span total 187, same shape as the API 36 S trace.

## Follow-ups

### R hang spans, as stored

Trace `omitted` (the R p50 run). All 48 `/hang/` spans are children of `App Startup`. The trace-explorer span table lists every one with status `deadline_exceeded`. Durations run from 1418 ms (`/hang/47`) to 1766 ms (`/hang/0`). The table's timestamp column is `2026-11-24T17:53:29Z` on every row; that column is the start. The span document for `/hang/0` (`omitted`) has start `2026-11-24T17:53:29.361Z` and end `2026-11-24T17:53:31.127Z`. The ends sit at the `app.startup` finish, about 2.1 s into the trace, not at a 30 s deadline.

The span detail for that same hang shows status **unknown** and the attribute payload has no status field. The app log at `beforeSendTransaction` matches that payload: null status, null end. The explorer table is the surface that shows `deadline_exceeded` and a duration. The waterfall page for this org asked for sign-in, so this is the table and the span detail, not a screenshot of the waterfall.

### F

From the original 10 runs, `forceFinish(OK)`: `ui.load` has 140 children (136 `http.client`, all status `ok`, including the 48 hangs). Envelope p50 134821 bytes. `REF_POST_PATH issued=36` and `after=0`. The only transactions are `ui.load` and `app.start`, so the 36 post-Path requests do not appear on a sent transaction.

`files/force_status` = `ABORTED`, three cold starts, same traffic. `ui.load` status `aborted`, duration 2.502 s, 140 children, envelope 134816 / 134829 / 134847 bytes. HTTP status `ok` 88, `aborted` 48 on every run. Hang end offsets are 2.502 s. Post-Path `issued=36`, `after=0`, and again no other transaction carries them. Stored trace `omitted` has the same split: 88 `ok`, 48 `aborted`.

### Alternative traffic mix

`files/mix` is the share knob. `pre=10 post=120` is 10 requests before the Path and 120 after it (share 0.077 of those 130). The 48 hang pairs are unchanged. Five cold starts each of S and R. Every run issued 120 post-Path requests.

| | S `ui.load` | R `ui.load` | R `app.startup` |
| --- | --- | --- | --- |
| envelope, min / p50 / max | 206843 / 207202 / 207283 | 35277 / 35278 / 35281 | 93611 / 94073 / 94478 |
| children | 230 (226 `http.client`) | 4 (0 `http.client`) | 106 (106 `http.client`) |
| where the 120 after the Path are | all 120 on `ui.load` | on no sent transaction | on no sent transaction |

Reference envelopes for comparison: S `ui.load` 165812, R `ui.load` 39375, R `app.startup` 126610. S stays `deadline_exceeded` at about 30.48 s. R `ui.load` stays `ok` at 2.502–2.506 s.

## Target shape (listener + interceptor, unclosed body)

This is a different workload from the sections above. The app now issues 97 requests from a fixed schedule: 75 paired calls (`/pair/`) and 22 single calls (`/single/`). 41 start before the Path (36 pairs and 5 singles) and 56 start after it (39 pairs and 17 singles). Starts run from 0.60 s to 6.70 s, with the busiest window at 2–3 s, and one request at 6.7 s. The Path is at 2.55 s. The server answers every request after 200 ms. Read timeout is 10 s. Nothing is left on a socket that never responds.

The dual-span idea is a guess, not a fact about the SDK. The client installs `SentryOkHttpEventListener` and `SentryOkHttpInterceptor`, and the paired calls do not close the response body. SDK 8.59 reuses the listener's span when the interceptor sees the call, and that span is finished when the interceptor returns the response. The measurement below is what that trial did.

The twin pattern did not appear. Each request produced one `http.client` span. Every one of those spans finished. None stayed open until a 30 s deadline. Finished durations were about 0.20–0.35 s (the longest single span in the file-I/O-off S set was 0.354 s). Scheduler lateness was 4–16 ms. `REF_SHAPE_DONE` logged `held=74` because the last response had not come back at the moment the scheduler finished enqueueing; `failures=0` on every run. `files/mix` is still read and logged, and this schedule ignores it.

Device: arm64 emulator, API 36, debug. Ten cold starts per case. p50 of 10 is the average of the 5th and 6th sorted values. The file-I/O-off runs are the main case. The file-I/O-on runs are a second build (`-PfileIo=true`).

### File I/O off

Every S and R_UNBOUND run had the same HTTP shape: 97 `http.client`, 41 starting before the Path and 56 after, status `ok` on all 97, 0 unfinished, `file=0`, `db=0`, 75 `/pair/` and 22 `/single/`. The start histogram was the same on every one of those 20 runs: 5 before 1 s, 12 from 1–2 s, 24 from 2–2.55 s, 31 from 2.55–3 s, 23 from 3–5 s, 2 from 5–7.5 s (the 5.0 s request and the 6.7 s straggler), and none later. `ui.load` has 4 non-HTTP children (initial display, full display, onCreate, onStart), all before the Path, so the child split is 45 / 56.

| | S `ui.load` | R `ui.load` | R `app.startup` | R_UNBOUND `ui.load` | R_UNBOUND `app.startup` |
| --- | --- | --- | --- | --- | --- |
| status | `ok` on 10/10 | `ok` on 10/10 | `ok` on 10/10 | `ok` on 10/10 | `ok` on 10/10 |
| duration, min / p50 / max | 6.908 / 6.915 / 6.919 | 2.552 / 2.556 / 2.561 | 2.119 / 2.145 / 2.184 | 6.906 / 6.912 / 6.921 | 2.077 / 2.142 / 2.173 |
| children, pre / post Path | 45 / 56 | 4 / 0 | 41 / 0 | 45 / 56 | 0 / 0 |
| `http.client`, pre / post | 41 / 56 | 0 / 0 | 41 / 0 | 41 / 56 | 0 / 0 |
| unfinished at send | 0 | 0 | 7 / 8 / 9 | 0 | 0 |
| full display | 2.551 / 2.554 / 2.558 | equals duration | — | 2.551 / 2.553 / 2.557 | — |
| envelope | 108053 / 108065 / 108077 | 37657 / 37660 / 37660 | 45118 / 45746 / 46489 | 108051 / 108071 / 108086 | 17956 / 17957 / 18274 |
| "won't be bound" | 0 | 1 per run | 1 per run | 0 | 0 |

S does not reach a 30 s deadline. The last child is the 6.7 s request, it finishes in about 0.2 s, and `ui.load` ends with it (`ok`). Full display stays inside 2.55 s ± 0.05 s.

R binds `app.startup`, so `ui.load` is not bound and ends at full display with the four display spans and no HTTP. The 41 pre-Path calls are children of `app.startup`. The 56 post-Path calls are on no sent transaction, because `app.startup` has already been finished. At `beforeSend`, 7 to 9 of the 41 HTTP spans were still unfinished (null end, status null; one run logged `ok:1,none:8` among those still open). The rest were `ok`.

Stored product for R run 1, trace `omitted`: 34 `http.client` spans `ok` (about 204–290 ms) and 7 `deadline_exceeded`. Those seven are the ones still open at send time. Their stored durations are 70, 94, 117, 140, 150, 162, and 185 ms (`/pair/35` down through `/pair/30`, plus `/single/4`). The span document for `/pair/35` (`omitted`) has start `1795551914.728` and end `1795551914.797972`, parented to the `app.startup` span, status **unknown**, and no status attribute. The explorer table is the surface that says `deadline_exceeded`. The end is about 70 ms after the start, at the `app.startup` finish (about 2.2 s), not at 30 s. `beforeSend` had seen a null end and a null status, same disagreement as the older hang spans.

R_UNBOUND does not bind, so `ui.load` matches S and `app.startup` finishes with 0 children. Trace `omitted` (run 5, `ui.load` 6.912 s).

### F on this shape

`files/force_status=ABORTED`, mode `F`, ten cold starts. `REF_FORCE_FINISH op=ui.load status=aborted` on every run. `ui.load` status `aborted`, duration 2.551 / 2.5545 / 2.561 s, 45 children all before the Path, 41 `http.client`. The calls that had already finished stay `ok` (33 or 34). The 7 or 8 still in flight at the Path are `aborted` (4 runs were `ok:34,aborted:7`, 6 runs were `ok:33,aborted:8`). Unfinished count at send is 0, because `forceFinish` closed them. Envelope 48864 / 49136.5 / 49470. The 56 post-Path requests are on no sent transaction. No `file.*` or `db.*` spans. Trace `omitted` (run 10).

`F_BOUND` starts the same bound `app.startup` as R, then calls the same `forceFinish`. Ten cold starts. Every run logged `REF_FORCE_FINISH skipped op=app.startup` and one "won't be bound" line for `PathActivity`. `forceFinish` does not touch `ui.load` once something else is the scope transaction. `ui.load` still ends `ok` at full display (2.552 / 2.553 / 2.557 s, 4 children, 0 HTTP), because the HTTP spans are on the bound transaction and nothing is holding `ui.load` open. `F_BOUND` does not call `startupTx.finish()`, so `app.startup` runs to its own 30 s deadline: status `deadline_exceeded`, duration 30.001 / 30.002 / 30.004 s, 97 children (41 before the Path, 56 after), all `http.client`, all `ok`, 0 unfinished at send. Envelope 104734 / 104745 / 104775. Trace `omitted`.

### File I/O on

Same schedule, `-PfileIo=true`, ten S and ten R. HTTP counts match the file-I/O-off runs. `db` stayed 0.

S `ui.load`: duration 6.911 / 6.915 / 6.925 s, status `ok`, HTTP 97 (41 / 56), unfinished 0. Children 109 / 109 / 111. The extra children are `file.*`: 8 / 8 / 10 (seven runs had 8, two had 9, one had 10). Full display 2.552 / 2.553 / 2.586 s. Envelope 112008 / 112019.5 / 112820. Stored trace `omitted` (8 `file.read`, DataStore `preferences_pb` plus two smaller reads) has no `file.write` and no `db.*`. Trace `omitted` (the run with 10 file spans) adds one `file.write` and two extra reads. Those file spans sit on `ui.load`, which is why some runs show 52 or 53 children before the Path and 57 or 58 after, against 41 and 56 HTTP spans.

R `ui.load` stays 4 children, 0 HTTP, 0 file spans, `ok`, 2.551 / 2.553 / 2.561 s. `app.startup` has 49 children on every run: 41 `http.client` plus 8 `file.read`, all before the Path, 7 or 8 HTTP still unfinished at send (`none`), envelope 48887 / 49258 / 49628. The file spans moved with the bound transaction, same as the older file-I/O comparison. Trace `omitted`.

## Two Sentry listeners (`dupListener`)

Hypothesis under test: two `SentryOkHttpEventListener` instances on one OkHttp call create two `http.client` spans, and the first is never finished by the call.

Setup at the time of these runs: file I/O off, the same 97-request schedule, bodies closed on every call, `SentryOkHttpInterceptor` kept. `dupListener` had no `app.startup`, `dupListenerR` finished a bound `app.startup` at the Path, and `singleListener` used one listener. Those are now `before`, `after`, and `control_single_listener`. The other modes, which left `/pair/` bodies unclosed, are no longer in the app.

The listener arrangement is a guess that was checked. A composite that is not a `SentryOkHttpEventListener` holds one manually created `SentryOkHttpEventListener` and forwards every OkHttp callback to it. The Gradle plugin wraps that composite, because the composite is not that class, and the wrapper is the second listener. `canCreateEventSpan` skips its span only when the listener it wraps is already a `SentryOkHttpEventListener`, so it does not skip. A smoke that also put a second manual listener inside the composite produced three spans per `/pair/` call (two left open, one finished). That is why the measured client holds one manual listener and relies on the plugin wrapper for the other. `REF_DUP` logs that. The 22 `/single/` calls use a client whose listener is a single `SentryOkHttpEventListener`.

Target signature: 75 pairs; in every pair the open span starts in the same millisecond as its twin or up to 5 ms earlier, never later; the open span has only the request-time keys (`url`, `host`, `path`, `http.request.method`, `http.query`) and no status code, protocol, DNS, or timing keys; the twin has them; the open span ends at the transaction end.

On `dupListener`, every one of the 75 calls produced two spans. The open span is the earlier one, never the later one. It has the request keys and no status code, protocol, DNS, or timing keys, and it ends at the `ui.load` end. The twin has the status code and the timing keys. Three of the 750 pairs started 6, 7, and 15 ms earlier than the twin. The open span also carries `thread.id` and `thread.name` on every pair, and `ui.contributes_to_ttfd` on the 36 pairs that start before full display. DNS keys are on the first call's twin only, because the client reuses one HTTP/2 connection.

### `dupListener` (S behavior)

Ten cold starts. Every run: `per_call=2:75,1:22`, 172 `http.client` (77 before the Path, 95 after), 176 children (81 / 95), `file=0`, `db=0`, status `deadline_exceeded`. The 75 earlier spans are `deadline_exceeded` and end at the transaction (`earlier_end` logged `at_tx` on all 750). The 75 later spans are `ok` and end when the response returns. The 22 singles are one `ok` span each. At send, unfinished count is 0 because the deadline has already closed the open spans.

| run | duration | status | children | spans per call | pairs with delta 0 ms | max delta, ms | open span is |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 30.494 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 59 | 6 (`/pair/0`) | earlier, 75/75 |
| 2 | 30.490 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 59 | 1 | earlier, 75/75 |
| 3 | 30.478 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 64 | 15 (`/pair/67`) | earlier, 75/75 |
| 4 | 30.460 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 64 | 1 | earlier, 75/75 |
| 5 | 30.488 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 56 | 7 (`/pair/1`) | earlier, 75/75 |
| 6 | 30.491 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 58 | 4 | earlier, 75/75 |
| 7 | 30.464 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 60 | 2 | earlier, 75/75 |
| 8 | 30.490 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 59 | 1 | earlier, 75/75 |
| 9 | 30.473 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 62 | 1 | earlier, 75/75 |
| 10 | 30.441 | `deadline_exceeded` | 176 | 2 on 75, 1 on 22 | 66 | 1 | earlier, 75/75 |

Duration min / p50 / max: 30.441 / 30.483 / 30.494 s. Full display 2.552 / 2.554 / 2.557 s. No pair had a negative delta. The open span was never the later one.

Keys, the same on all 10 runs. Open span, 39 pairs: `host`, `http.query`, `http.request.method`, `path`, `thread.id`, `thread.name`, `url`. Open span, the other 36 (the ones that start before full display): those plus `ui.contributes_to_ttfd`. Absent on all 750 open spans: `http.response.status_code`, `protocol`, `dns_addresses`, `domain_name`, and the timing keys. Twin, every pair: those request keys plus `http.response.status_code`, `protocol`, `http.response_content_length`, `http.connection.request_headers_ms`, `http.connection.response_headers_ms`, `http.connection.response_body_ms`, and the four `frames.*` keys. DNS and proxy keys (`dns_addresses`, `domain_name`, `http.client.resolve_dns_ms`, `http.connect_ms`, `proxies`) were on the first call's twin only. On run 2 that was 1 of 75. The client uses HTTP/2 prior knowledge, so later calls reuse the connection and do not run DNS again. That reuse was chosen earlier to keep call durations short, and it is why most twins have no DNS keys.

Stored, run 2, trace `omitted`. Span search: 75 `deadline_exceeded` and 97 `ok`. `/pair/0` open span `omitted` starts at `1795631635.439` and ends at `1795631665.325629` (duration 29886.6 ms). `ui.load` `omitted` ends at `1795631665.326`. The open end is 0.37 ms before the transaction end. The twin `omitted` starts at `1795631635.44` (1 ms later) and ends at `1795631635.683198` (243 ms, search status `ok`). The span document for both says status unknown and has an empty data map. The keys and the `deadline_exceeded` / `ok` split above are from `beforeSend` and from the span search table.

### `dupListenerR` (R behavior)

Ten cold starts. `ui.load` is not bound. Every run: status `ok`, 4 children, 0 `http.client`, one "won't be bound" line for `PathActivity`. Duration 2.551 / 2.553 / 2.556 s, equal to full display.

`app.startup` holds only the 41 pre-Path calls: 36 pairs and 5 singles, 77 `http.client`, 0 after the Path. The 39 post-Path pairs and 17 post-Path singles are issued and are on no sent transaction, because `app.startup` is finished at the Path. Duration 2.104 / 2.146 / 2.171 s, status `ok`.

Per pair on `app.startup`, all 10 runs, 36 pairs each. Delta 0 to 4 ms, never negative, open side never the later span alone. The earlier span's keys are the request set plus `thread.id` and `thread.name`, with no status, protocol, DNS, or timing keys, on all 360. At send its status is `none` and its end is `none` (still unfinished). The later span is `ok` with status, protocol, and timing keys when the response has returned. On 6 to 12 pairs per run the response had not returned yet, so both spans were unfinished at send (`open_is=both`); 4 to 12 of those later spans were also missing status code or protocol in their data at that moment.

Stored, run 1, trace `omitted`. Span search: 44 `deadline_exceeded` and 33 `ok`, matching the 44 unfinished at send (`none:44,ok:33` on that run). `/pair/0` open span `omitted` starts at `1795632030.324` and ends at `1795632032.275313`, the same timestamp as `app.startup` `omitted`. The twin `omitted` starts at `1795632030.325` (1 ms later), ends at `1795632030.565787`, search status `ok`. `/pair/35` is one of the pairs still in flight at the finish: both spans start at `1795632032.202` and both end at the `app.startup` end, search status `deadline_exceeded`. Span documents again say status unknown and carry an empty data map.

### `singleListener` (duplicate removed)

Ten cold starts, same schedule, bodies closed, one `SentryOkHttpEventListener` on every call. Every run: `per_call=1:97`, no pairs, 97 `http.client` all `ok`, 0 unfinished, children 45 / 56, spans 101, `file=0`, `db=0`. `ui.load` status `ok`, duration 6.907 / 6.910 / 6.919 s. Full display 2.551 / 2.553 / 2.554 s. Trace `omitted` (run 1, 6.910 s). Removing the second listener removes the open span, and `ui.load` ends when the last child finishes instead of at the 30 s deadline.
