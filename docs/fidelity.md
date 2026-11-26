# Fidelity

The app a reader runs is `before`, `after`, and `control_single_listener`. The workload is 75 paired calls with two Sentry listeners and 22 single calls, bodies closed, file I/O off. That is a change from the earlier modes: basis measured for the workload (it is what produced `ui.load` about 30.5 s, `deadline_exceeded`, 176 children), and changed for the names (`before` was `dupListener`, `after` was `dupListenerR`, `control_single_listener` was `singleListener`). `R_UNBOUND`, `F`, and the N=40/K=48 workload were removed from the runnable app. Basis: changed. One-line notes are in `extras/`.

The two-listener setup is a construction in this app. Basis: guessed, then measured. It reproduces the signature that was checked: the open span starts in the same millisecond as its twin or earlier, never later; it has the request keys and no status code or timing keys; the twin has the status code and the timing keys. Known gaps, basis measured and guessed: HTTP/2 prior knowledge reuses one connection, so DNS keys appear on the first call's twin only, and the Gradle plugin version 6.24.0 is a guess. The open span also carries `thread.id`, `thread.name`, and, before full display, `ui.contributes_to_ttfd`. Three of 750 pairs on the earlier ten-run set started 6, 7, or 15 ms earlier. Those are still earlier, not later.

Each row below is something the reference was supposed to share with the trace the symptom was taken from. Basis is how that detail was known. The table is the original comparison: 40 burst requests, 48 hang/twin pairs, a 60 s read timeout. The app no longer runs that workload. Device for those values: arm64 emulator, API 36, debug, file I/O instrumentation off. Ten cold starts are in `report.md`.

| Item | Target | Basis | Match | Our value | Comparison |
| --- | --- | --- | --- | --- | --- |
| sentry-android | 8.59.0 | given | must-match | 8.59.0 resolved, logged `sdk_resolved=8.59.0` | same |
| Gradle plugin | unknown; 6.24.0 used | guessed | — | 6.24.0. Its catalog pins SDK 8.61.0; `resolutionStrategy` forces 8.59.0 | unknown target |
| `isEnableStandaloneAppStartTracing` | true | given | must-match | true | same |
| `SentryAndroid.init` then `Sentry.extendAppStart()`, synchronous, in `Application.onCreate` | that order | inferred | must-match | that order, same method, same thread | same |
| `isEnableTimeToFullDisplayTracing` | true | given | must-match | true | same |
| `Sentry.reportFullyDisplayed()` when the Path is shown | yes | given | must-match | called from the init-status coroutine | same |
| `finishExtendedAppStart()` from a coroutine after the Path, after an init-status flow | yes | given | must-match | `MutableStateFlow` collected on `Dispatchers.Default`, then finish | same |
| `deadlineTimeout`, `idleTimeout`, `maxSpans` on `SentryOptions` | not set; trace shows a 30 s deadline | given | must-match | not set. Logged defaults: deadline 30000, idle 3000, maxSpans 1000 | same |
| `tracesSampleRate` | unknown; 1.0 used | assumed | — | 1.0 | unknown target |
| OkHttp via the Gradle plugin | yes | given | must-match | `InstrumentationFeature.OKHTTP` on. App code adds no interceptor | same |
| `FILE_IO` | off (disabled in the source app). Second build with it on | given | must-match | Comparison set is `fileIoOff`. `fileIoOn` is a second Gradle invocation (`-PfileIo=true`) because plugin 6.24.0 has one feature set per build. Size numbers are in `report.md` | same for the comparison build |
| OkHttp event listener | unknown. Plugin default assumed to be interceptor only | assumed | — | Not installed by app code. The built client's listener class was `io.sentry.okhttp.SentryOkHttpEventListener`. Plugin 6.24.0 rewrites `OkHttpClient` when the OKHTTP feature is on | different from the assumption |
| `FragmentLifecycleIntegration`, auto fragment tracing off | add it, tracing false | given | nice-to-match | Added in the init callback with breadcrumbs on and tracing off. Breadcrumbs were not specified; the SDK's own install turns them on. Dedup keeps the last integration | close |
| `isEnableNdk` | false | given | doesn't-matter | false, and the NDK artifacts are excluded so the build resolves | same |
| Launch Activity hosts a Path list and bottom tabs, and stays there | yes | given | must-match | `PathActivity`, list of rows, Path / Notes / Settings fragments. Process is not finished | same |
| DataStore reads and writes during startup | yes | given | nice-to-match | 6 preference read/write pairs on a background thread. The count 6 is assumed | close |
| Device | emulator API 36 arm64, and API 34 if installed | guessed | — | API 36 arm64 is the 10-run verdict set. API 34 arm64, 9 cold starts of S: `ui.load` p50 30.275 s, `deadline_exceeded`, 176 children. The first API 34 run is slower (see `report.md`) | close |
| Navigation integration | unknown; leave off | assumed | — | dependency not present. Logged `navigation=false` | matches the choice |
| User interaction tracing | unknown; leave off | assumed | — | not set. Logged `userInteraction=false` (SDK default) | matches the choice |
| Build type | unknown; debug | assumed | — | debug, `isMinifyEnabled = false` | matches the choice |
| `ui.load` duration | about 30.5 s, tolerance 23–38 s, status `deadline_exceeded` | given | must-match | S, 10 runs: 30.447 / 30.474 / 30.505 s, status `deadline_exceeded` on 10/10 | same |
| `ui.load` child count | about 177, tolerance 133–221, almost all `http.client` | given | must-match | 176 on every S run, 172 of them `http.client`. `N=40`, `K=48` | close |
| `ui.load.initial_display` | about 0.9 s | given | must-match | S: 0.766 / 0.798 / 0.835 s. Hold is 600 ms after process start. A 900 ms hold measured 1.19 s on a smoke run, so the hold was lowered | close |
| `ui.load.full_display` end | about 2.55 s, tolerance ±25% (1.91–3.19) | given | must-match | S: 2.501 / 2.504 / 2.507 s | same |
| `activity.load` onCreate / onStart | about 100 ms / about 30 ms | given | must-match | S onCreate 101.0 / 101.8 / 103.7 ms. onStart 30.8 / 32.6 / 57.1 ms. The methods pad up to the target and do not pad down. The 57.1 ms onStart is one run | close |
| Hung `http.client` ends at the deadline with `deadline_exceeded`, each with a twin of 0.4–0.8 s | yes | given | must-match | S: 48 hangs, status `deadline_exceeded`, end offset equal to the transaction end. Twin durations 0.518–0.765 s. The two `enqueue()` calls in a pair are 3.8 ms apart at p50 and 63 ms apart at the worst pair | same on duration and status. close on "same millisecond" |
| Extended app start ends with full display | yes | given | must-match | S: `app.start` p50 2.504 s, extended-span end p50 2.503 s, `full_display` p50 2.504 s | same |
| `critical_path.step` children of the extended span | 3 spans, that name | given | must-match | 3 on every run. The log counts a span only when its parent id is the extended span. The stored S trace shows the three under `app.start.extended` | same |

## Choices that were not in the fingerprint

These can move a number. They are not silent.

| Choice | Why | Could it change the result |
| --- | --- | --- |
| `isDebug = true` | The "won't be bound" line is DEBUG. Without it the line is not emitted | Small log overhead. Unlikely to move a 30 s deadline |
| Session replay sample rates set to 0 | Fingerprint said nothing. A non-zero default would add a replay envelope and distort envelope size | Envelope size, not the `ui.load` deadline |
| `retryOnConnectionFailure = false` | OkHttp's default is true. A retry would add a second span after the hang fails | Child count, if left on |
| Dispatcher `maxRequestsPerHost = 256` | OkHttp's default is 5, so localhost would queue the pairs and the twin would not be in flight with its hang | Twin duration and how many spans are open at the deadline |
| HTTP/2 prior knowledge | Opening one TCP connection per call made twin durations exceed 0.8 s on the first smoke (max 2.02 s). After this, a smoke run measured twins at 0.53–0.70 s | Protocol and connection count. The open-span mechanism does not depend on it |
| Server delay 500 ms | The trace gives the client duration band, not the server delay | Twin duration leaves 0.4–0.8 s if the emulator stalls |
| `N=40`, `K=48` | Chosen so S lands near 177 children: 40 burst + 36 post-path + 48 hangs + 48 twins + 4 non-HTTP spans = 176 | This is the knob for the child count |
| First-frame hold 600 ms | A cold Activity on this emulator draws sooner than 0.9 s. Hold of 900 ms from process start measured 1.19 s; 600 ms measured 0.80–0.83 s on the next smokes | `initial_display` only |
| Mode file instead of only a launch extra | The extra is not visible in `Application.onCreate`, and `R` has to start `app.startup` there | None, if the file and the extra name the same mode |
| `sdkDebug`, release name `android-startup-reference@1.0`, environment `debug` | So the project shows which mode ran | No effect on span deadlines |
| OkHttp event listener present | Assumption was interceptor only. Measurement contradicted that. Left in place because removing it would mean fighting the plugin, which is not what a default app does | One span per call was observed (`http` count equals calls, not double), so it did not double the child count |

## Later shape: listener, interceptor, unclosed body

Guess, measured afterwards. Not a claim about how the original trace was produced.

That trial's client called `.eventListener(SentryOkHttpEventListener())` and `.addInterceptor(SentryOkHttpInterceptor())`. The 75 `/pair/` calls left the response body unclosed. The 22 `/single/` calls closed it. Read timeout was 10 s. The server answered every request after 200 ms. The app no longer runs this client.

What that did, ten cold starts, file I/O off:

- One `http.client` span per request. 97 spans, not 172. No request produced a short span and a second span left open until a deadline.
- Finished spans were about 0.20–0.35 s. None approached 0.9 s, and none was unfinished on `ui.load` in S or R_UNBOUND.
- Full display stayed at 2.55 s ± 0.05 s. Request starts ran from 0.60 s to 6.70 s and peaked between 2 s and 3 s, with one start at 6.7 s. The 77-before / 95-after split was the count those starts would have had if each pair had been two spans. The measured split is 41 HTTP starts before the Path and 56 after.
- S ends `ui.load` at about 6.92 s with status `ok`, because the last child finishes then. It does not reach the 30 s deadline.
- On R, the 7–9 HTTP spans still in flight when `app.startup` finishes are stored as `deadline_exceeded` with durations of 70–185 ms, ending at that finish. The span document for one of them has status unknown and no status field. `beforeSend` saw a null end and a null status.
- `F` with `ABORTED` marks those in-flight spans `aborted` and ends `ui.load` at the Path. `F_BOUND` skips `forceFinish` because the scope transaction is `app.startup`. `ui.load` still ends at full display. `app.startup` is not finished by that mode, so it runs to its own 30 s deadline with every HTTP span already `ok`.
- File I/O off: `file=0` and `db=0` on every transaction in S, R, R_UNBOUND, F, and F_BOUND. File I/O on: 8 `file.read` on the bound transaction in the common case (10 file spans on one S run, including one `file.write`). No `db.*` spans. Details and trace ids are in `report.md`.

## Two listeners (`dupListener`)

Guess, then measured. This is the client the app runs now. `before` is `dupListener`, `after` is `dupListenerR`, and `control_single_listener` is `singleListener`. Those three names were a choice for the trial and were renamed for the reader. Basis: changed.

The composite is not a `SentryOkHttpEventListener`. It holds one manual `SentryOkHttpEventListener` and forwards every callback. The plugin wraps the composite, and that wrapper is the second listener. A smoke with two manual listeners inside the composite produced three spans per paired call, so the measured client does not do that.

On `dupListener`, 10 cold starts, file I/O off: 75 calls produced two spans and 22 produced one. The earlier span has the request keys plus `thread.id`, `thread.name`, and (before full display) `ui.contributes_to_ttfd`, and no status code, protocol, DNS, or timing keys. It ends at the `ui.load` end with `deadline_exceeded`. The later span is `ok` and has status, protocol, and timing. DNS keys are on the first call's twin only, because the client reuses one HTTP/2 connection. Three of 750 pairs started 6, 7, or 15 ms earlier than the twin, and none started later. `singleListener` is one span per call and `ui.load` ends `ok` at about 6.91 s. `report.md` has the per-run numbers and the stored read-back.
