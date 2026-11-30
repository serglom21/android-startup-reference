# android-startup-reference

Small Android app that reproduces one startup trace on a Sentry project you own. Package `dev.sample.startupref`. The build to run is debug, file I/O instrumentation off.

## What you should see

![before: ui.load runs to the 30 s deadline. 30.47 s, deadline_exceeded, 176 children.](docs/images/before-ui-load.png)

before: ui.load runs to the 30 s deadline. 30.47 s, deadline_exceeded, 176 children.

![after: ui.load ends at full display. 2.55 s, ok, 4 children.](<img width="1336" height="630" alt="Screenshot 2026-11-30 at 10 37 41 AM" src="https://github.com/user-attachments/assets/5abcd695-8d78-4c59-bb68-802642b56186" />)

after: ui.load ends at full display. 2.55 s, ok, 4 children.

![after: the startup requests are under app.startup. 2.10 s, ok, 77 children. Spans still open when it finishes are stored as deadline_exceeded.](<img width="1338" height="636" alt="Screenshot 2026-11-30 at 10 37 53 AM" src="https://github.com/user-attachments/assets/4613b32c-8d50-4fee-a325-9a12923b64f6" />)

after: the startup requests are under app.startup. 2.10 s, ok, 77 children. Spans still open when it finishes are stored as deadline_exceeded.

![control_single_listener: duplicate listener removed. 6.91 s, ok, 101 children.](docs/images/control-ui-load.png)

control_single_listener: duplicate listener removed. 6.91 s, ok, 101 children.

You need JDK 17, an Android SDK, and `adb` on your PATH. Exactly one device or emulator must show as `device` in `adb devices` before the install command. The numbers below were measured on an arm64 API 36 emulator.

The app issues 75 paired HTTP calls and 22 single calls to an in-process server, from 0.6 s to 6.7 s after process start. The Path is at 2.55 s. Every response body is closed. The two `SentryOkHttpEventListener` instances on each paired call are a construction in this app that reproduces the trace signature. They are not a claim about how another app installed its listeners. In `before` there is no custom `app.startup`, so `ui.load` stays open until the 30 s deadline: 75 `http.client` spans never finish, and the transaction has 176 children. In `after`, a bound `app.startup` is finished at the Path, and `ui.load` ends at full display.

Copy `local.properties.example` to `local.properties`. Set `sdk.dir` to your Android SDK (the same path as `ANDROID_HOME`) and `SENTRY_DSN` to your project's DSN. The DSN is read only from that file.

From this directory:

```bash
./gradlew :app:assembleFileIoOffDebug
adb install -r app/build/outputs/apk/fileIoOff/debug/app-fileIoOff-debug.apk
```

In another terminal, `adb logcat -s StartupRef:I`. Wait for `REF_DONE`, about 42 s after start. Cold-start between runs. If `files/mode` is missing, the app runs `before`.

```bash
adb shell am force-stop dev.sample.startupref && adb shell "run-as dev.sample.startupref sh -c 'mkdir -p files && printf %s before > files/mode'" && adb shell am start -n dev.sample.startupref/.PathActivity --es mode before
```

```bash
adb shell am force-stop dev.sample.startupref && adb shell "run-as dev.sample.startupref sh -c 'mkdir -p files && printf %s after > files/mode'" && adb shell am start -n dev.sample.startupref/.PathActivity --es mode after
```

```bash
adb shell am force-stop dev.sample.startupref && adb shell "run-as dev.sample.startupref sh -c 'mkdir -p files && printf %s control_single_listener > files/mode'" && adb shell am start -n dev.sample.startupref/.PathActivity --es mode control_single_listener
```

## What to look at in Sentry

Ten cold starts on an arm64 API 36 emulator, from the build these instructions produce. Numbers are min / p50 / max.

`before`, transaction `PathActivity` (`ui.load`): 30.409 / 30.469 / 30.544 s, status `deadline_exceeded` on every run, 176 children on every run. Full display 2.551 / 2.553 / 2.562 s.

`after`, `PathActivity` (`ui.load`): 2.551 / 2.5535 / 2.558 s, status `ok` on every run, 4 children on every run, no `http.client`. `App Startup` (`app.startup`): 77 children on every run, all from calls that started before the Path, 43 / 44 / 45 of them unfinished at send. Status `ok`. One log line says `PathActivity` won't be bound.

`control_single_listener`, `PathActivity` (`ui.load`): 6.906 / 6.910 / 6.916 s, status `ok` on every run, 101 children on every run, one `http.client` span per call.

## Where the code is

Init is `app/src/main/java/dev/sample/startupref/StartupRefApp.kt` lines 41–42: `SentryAndroid.init`, then `Sentry.extendAppStart()`. `after` starts the bound transaction at line 43.

The Path finish is `onPath` in that file, lines 213–218. The order is `reportFullyDisplayed()`, then on `after` `startupTx.finish(SpanStatus.OK)`, then `finishExtendedAppStart()`.

## Signature this construction matches

On a `before` trace, 75 descriptions appear on two `http.client` spans.

- The open span starts in the same millisecond as its twin, or earlier. It does not start later.
- The open span has the request keys (`url`, `host`, `path`, `http.request.method`, `http.query`) and no status code or timing keys. It ends when `ui.load` ends.
- The twin has the status code and the timing keys, and its status is `ok`.

`control_single_listener` is the same schedule with one listener: one span per call, and `ui.load` ends `ok` when the last call finishes, near 6.9 s.

Known gaps: the client uses HTTP/2 prior knowledge and reuses one connection, so DNS keys appear on the first call's twin only. The Gradle plugin version `6.24.0` is a guess. The SDK is forced to `8.59.0`.

Older trials that this app no longer runs are noted in `extras/`. The run tables are in `report.md`.
