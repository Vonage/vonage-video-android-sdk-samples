# Basic-Video-Chat-Graceful-Teardown

This sample demonstrates and fixes a specific gap in typical call-ending
guidance: when a user swipes a video-calling app away from Recents
mid-call, nothing calls `session.disconnect()`. A graceful call
termination - releasing camera/mic resources, tearing down the
publisher/subscriber, and freeing memory - requires the session to be
disconnected explicitly. The best-suited hook for that is
`Service.onTaskRemoved()`, not `Activity.onDestroy()`.

The fix uses a process-scoped session holder plus a small lifecycle `Service`
hooking `Service.onTaskRemoved()` - the callback Android fires specifically
when a task is removed from Recents - instead of relying on
`Activity.onDestroy()` alone. See [Concepts: onDestroy() vs
onTaskRemoved()](#concepts-ondestroy-vs-ontaskremoved) below for the full
reasoning.

Main features:
* Connect to a Vonage/OpenTok session, publish, and subscribe, same as the
  other samples in this repository.
* `CallSessionHolder`: a process-scoped, idempotent session owner,
  independent of any Activity.
* `SessionLifecycleService`: hooks `onTaskRemoved()` and calls
  `CallSessionHolder.disconnectOnce(TASK_REMOVED)`.
* A gated, correct `Activity.onDestroy()` handler for normal exits
  (`isFinishing && !isChangingConfigurations`), so rotation never disconnects
  a live call.
* A debug panel with a live, Logcat-mirrored, disk-persisted event log, so a
  swipe test (which kills the process you're inspecting) can still be read
  after the fact.
* Demo switches to toggle the `onDestroy()` path, and run the lifecycle
  service as plain vs. foreground. `onTaskRemoved()` always disconnects and
  is not gated by a switch.

## Configure the app

Open `OpenTokConfig` and configure `API_KEY`, `SESSION_ID`, and `TOKEN`. You
can obtain these from your [Vonage dashboard](https://dashboard.vonage.com/)
or [TokBox account](https://tokbox.com/account/#/).

### (Optional) Deploy a back end web service

For a production application, `SESSION_ID` and `TOKEN` should be generated
by your app server, because credentials expire and are tied to a given
session. To quickly deploy a pre-built server:

| PHP server | Node.js server |
| --- | --- |
| <a href="https://heroku.com/deploy?template=https://github.com/opentok/learning-opentok-php" target="_blank"><img src="https://www.herokucdn.com/deploy/button.png" alt="Deploy"></a> | <a href="https://heroku.com/deploy?template=https://github.com/opentok/learning-opentok-node" target="_blank"><img src="https://www.herokucdn.com/deploy/button.png" alt="Deploy"></a> |
| [Repository](https://github.com/opentok/learning-opentok-php) | [Repository](https://github.com/opentok/learning-opentok-node) |

After deploying, open `ServerConfig` and set `CHAT_SERVER_URL` to your
domain. This application ignores `OpenTokConfig` credentials when
`CHAT_SERVER_URL` is a valid URL.

## Architecture in this sample

```
CallActivity / JoinActivity (UI only)
        |
        v
CallSessionHolder (process-scoped, owns the Session, idempotent disconnect)
        |
        +--> starts/stops --> SessionLifecycleService (onTaskRemoved hook)
        |
        v
Session.connect() / .disconnect()  (Vonage/OpenTok SDK)
```

- `CallSessionHolder` (`CallSessionHolder.kt`) is the single owner
  of the `Session`, `Publisher`, and `Subscriber`. Activities only observe
  it through a listener interface; they never hold the session directly, so
  rotation and navigation cannot affect it.
- `SessionLifecycleService` (`lifecycle/SessionLifecycleService.kt`) is started
  when `connect()` is called and stopped once disconnect completes. Its
  only real job is `onTaskRemoved()`.
- `disconnectOnce(reason: DisconnectReason)` is guarded by an atomic flag:
  whichever of "explicit exit" or "swipe" calls it first does the work; the
  other is logged as skipped.
- `LifecycleLogger` writes every event to Logcat (tag `LIFECYCLE`), an in-memory
  list, and a small file in app-private storage (flushed synchronously),
  so a line logged right before the process is killed by a swipe is not
  lost, and can be read on the next launch via the Debug Log screen.

See [Concepts: onDestroy() vs onTaskRemoved()](#concepts-ondestroy-vs-ontaskremoved)
below for why this hook, and not `Activity.onDestroy()` alone.

Already have a simpler app shaped like
[`Basic-Video-Chat`](../Basic-Video-Chat) (one Activity owning the
`Session` directly) and just want the minimal patch instead of this whole
sample? See [tutorial_graceful_disconnect.md](tutorial_graceful_disconnect.md).

## Concepts: onDestroy() vs onTaskRemoved()

### `Activity.onDestroy()` answers the wrong question

`onDestroy()` tells you that *this Activity instance* is being torn down. It
does not tell you that the user left the app. It fires for several reasons
that have nothing to do with leaving a call:

- A screen rotation or other configuration change, when the Activity does
  not declare `android:configChanges` for it: Android destroys and
  immediately recreates the Activity.
- The developer option **Don't keep activities**: fires as soon as the app
  is backgrounded, even though the task and process stay alive.
- The system reclaiming a background Activity under memory pressure while
  the task and process live on.
- `finish()` and back navigation - legitimate exits.
- Any navigation pattern that destroys and recreates the Activity.

Disconnecting unconditionally in `onDestroy()` produces false positives: a
live call torn down on a plain rotation. Gating on
`isFinishing && !isChangingConfigurations` (see `CallActivity.onDestroy()`
in this sample) removes most of those false positives, but it still gives no
contract for swipe-from-Recents specifically: on some devices and Android
versions the Activity's `onDestroy()` runs before the process dies, on
others the process is reclaimed first and it never runs. It also cannot
report a later swipe if the Activity was already destroyed earlier while the
call stayed alive (common after backgrounding for a while).

### `Service.onTaskRemoved()` answers the right question, best-effort

`Service.onTaskRemoved(Intent rootIntent)` is called when the user removes a
task belonging to the app from Recents, provided the app has a running
service. Its advantages over `onDestroy()`:

- **Task-scoped, not Activity-scoped.** It does not care how many Activities
  were in the back stack, or whether one was destroyed and recreated
  earlier.
- **A documented contract for exactly this user action.** `onDestroy()` has
  no such contract for swipe.
- **Independent of UI framework.** XML Views, Jetpack Compose, or a mix
  behave identically, because the callback belongs to the Service, not to
  any View or Composable.
- **Still works after the Activity is gone**, as long as the Service is
  alive and the session lives outside the Activity (hence
  `CallSessionHolder` in this sample).

It is a better and more dependable signal for swipe than `onDestroy()`, but
it is **not a guarantee**. See the reliability table below, and [Known
limitations](#known-limitations) for the hard limits.

### Reliability table

| Scenario | `Activity.onDestroy()` | `Service.onTaskRemoved()` | Server heartbeat/timeout |
| --- | --- | --- | --- |
| User leaves via End Call / back / `finish()` | Yes (gate on `isFinishing`) | Not fired | Not needed |
| Rotation / config change | Fires (must NOT disconnect) | Not fired | Not needed |
| Don't keep activities, background | Fires (must NOT disconnect) | Not fired | Not needed |
| Swipe from Recents, service running | Often, but not guaranteed | Yes, best-effort | Backstop |
| Swipe from Recents, Activity already destroyed earlier | No | Yes, best-effort | Backstop |
| Swipe, OEM kills process first | No | Possibly no | Backstop |
| Settings > Force stop | No | No | Only option |
| `adb shell am kill` / low-memory kill | No | No | Only option |
| App crash / native crash | No | No | Only option |
| Network loss without app exit | No | No | Only option |

### Takeaways

1. `onTaskRemoved()` is the most dependable hook for swipe-from-Recents,
   provided its preconditions hold (see [Known limitations](#known-limitations)).
2. Neither callback is guaranteed. Both are best-effort.
3. Only server-side liveness detection covers Force Stop, process kills,
   crashes, and network loss.
4. The recommended design is layered: explicit exits, swipe-from-Recents,
   idempotent disconnect, and a server-side backstop.

### Compose note

`DisposableEffect`'s `onDispose` is a Compose-era version of the same
mistake `onDestroy()` makes: a Composable leaves composition on navigation,
configuration change, and structural recomposition, which is the same false
positive problem as rotation. Keep the session in `CallSessionHolder` (or a
`ViewModel` that only observes it); Composables should render and send user
intents, not own the session lifecycle.

## Demo settings (Join screen)

| Switch | Default | Effect |
| --- | --- | --- |
| Disconnect in onDestroy() | On | Turns the gated `onDestroy()` disconnect on/off, independent of `onTaskRemoved()` below. |
| Run lifecycle service as foreground service | Off | Promotes `SessionLifecycleService` to a foreground service (notification, `camera\|microphone` type) instead of a plain started service. |

`SessionLifecycleService.onTaskRemoved()` always calls `disconnectOnce()` -
it is not gated by a switch, since the swipe-from-Recents disconnect is the
whole point of this sample and isn't meant to be turned off.

## Debug panel

Tap **Debug Log** on either the Join or Call screen. It shows what the
*previous* process run logged (read from disk - useful right after a swipe
test, since the process you just swiped is gone by the time you look) and
then keeps appending live. Everything is also on Logcat:

```bash
adb logcat -s LIFECYCLE
```

## Testing

Watch the lifecycle log live while you exercise each scenario below:

```bash
adb logcat -s LIFECYCLE
```

The acceptance measure is server-side timing (participant-left, or a
dependent feature like captions actually stopping), not just the client
log - the log is for diagnosing what the client did and why, not for
proving the server saw it.

### Scenario 1: Rotation must NOT disconnect

Steps: join a call, then rotate the device/emulator.

Expected log:
```
CallActivity onPause isFinishing=false isChangingConfigurations=true
CallActivity onStop isFinishing=false isChangingConfigurations=true
CallActivity onDestroy isFinishing=false isChangingConfigurations=true
onDestroy: not disconnecting (isFinishing=false, isChangingConfigurations=true)
CallActivity onCreate isFinishing=false isChangingConfigurations=false
CallSessionHolder.connect ignored, a session is already active
```
`onDestroy()` fires (Android recreates the Activity for the config change),
but the `isChangingConfigurations` gate blocks the disconnect, and the
recreated Activity finds `CallSessionHolder` already holding the live
session instead of starting a second one. No `disconnectOnce(...)` line
should appear anywhere in this sequence, and the call stays up.

### Scenario 2: Normal exit (End Call button)

Steps: join a call, tap **End Call**.

Expected log:
```
disconnectOnce(USER_ACTION) WINNER, sending leave and closing the signaling socket
CallSessionHolder state -> DISCONNECTING
disconnectOnce(USER_ACTION) session.disconnect() called, awaiting onDisconnected
Session onDisconnected, stopping service
SessionLifecycleService stop requested
CallSessionHolder state -> DISCONNECTED
CallActivity onPause isFinishing=true isChangingConfigurations=false
CallActivity onStop isFinishing=true isChangingConfigurations=false
CallActivity onDestroy isFinishing=true isChangingConfigurations=false
disconnectOnce(ACTIVITY_FINISHING) skipped, already disconnecting or disconnected
```
`USER_ACTION` wins the disconnect race. `onDisconnected` arrives almost
immediately on the main thread and drives the actual teardown (stopping
the service, clearing state); a 500ms timeout fallback only fires if
`onDisconnected` never arrives (see Scenario 3). The subsequent
`onDestroy()` gate also qualifies (`isFinishing=true`,
`isChangingConfigurations=false`) and calls `disconnectOnce()` again, but
the idempotent guard logs it as `skipped` instead of disconnecting a
second time. Exactly one `WINNER` line should appear per call.

### Scenario 3: Swipe from Recents (onTaskRemoved)

Steps: join a call, go to the Home screen (don't tap End Call), open
Recents, and swipe the app's card away.

On an emulator/device where you can't swipe directly, simulate task
removal from a shell instead (find the task id first):
```bash
adb shell am stack list | grep basicvideochatgracefulteardown
adb shell am stack remove <taskId>
```
(`am stack remove` is the command available on recent Android/emulator
builds; some OS versions use `am remove-task <taskId>` instead.)

Expected log:
```
CallActivity onPause isFinishing=true isChangingConfigurations=false
onTaskRemoved pid=<pid> elapsedRealtime=<ms>ms
disconnectOnce(TASK_REMOVED) WINNER, sending leave and closing the signaling socket
CallSessionHolder state -> DISCONNECTING
disconnectOnce(TASK_REMOVED) session.disconnect() called, awaiting onDisconnected
Session onDisconnected, stopping service
SessionLifecycleService stop requested
CallSessionHolder state -> DISCONNECTED
SessionLifecycleService onDestroy pid=<pid>
```
The detail to verify is that `CallActivity.onDestroy()` is **not required**
for this to work: it's common for only `onPause`/`onStop` to run (or
nothing at all) before the process is reclaimed, yet `onTaskRemoved()`
still fires and `disconnectOnce(TASK_REMOVED)` still runs. If the process
is reclaimed before `onDisconnected` arrives, the 500ms timeout fallback
runs instead, logging `disconnectOnce timeout fallback firing, onDisconnected
NOT confirmed within 500ms` and stopping the service anyway. Confirm with
`dumpsys` that the service is gone afterward:
```bash
adb shell dumpsys activity services com.tokbox.sample.basicvideochatgracefulteardown
```
This should return no `ServiceRecord` for `SessionLifecycleService` once
the log shows `SessionLifecycleService onDestroy`.

### Scenario 4: Force Stop / process kill (no client hook fires)

Steps:
```bash
adb shell am force-stop com.tokbox.sample.basicvideochatgracefulteardown
adb shell am kill com.tokbox.sample.basicvideochatgracefulteardown
```

Expected log: **nothing.** Neither `onTaskRemoved`, nor `onDestroy`, nor
any `disconnectOnce(...)` line is logged, because the process is killed
outright with no callback. This confirms the [Known
limitations](#known-limitations) below: these paths are only covered by a
server-side heartbeat/timeout, not by any client code in this sample.

## Known limitations

`onTaskRemoved()` is best-effort, not a guarantee, and does not fire for
Force Stop, `adb shell am kill`, or crashes - none of which any Android
callback can observe. Full coverage of those requires a server-side
heartbeat/timeout backstop.

## Further Reading

* [tutorial_graceful_disconnect.md](tutorial_graceful_disconnect.md) - a minimal, step-by-step patch for adding this sample's `onTaskRemoved()` fix to a simpler, single-Activity app like [`Basic-Video-Chat`](../Basic-Video-Chat)
* Review [other sample projects](../)
* Read more about [Vonage Android SDK](https://developer.vonage.com/en/video/client-sdks/android/overview)
* Read more about [foreground services](https://developer.android.com/develop/background-work/services/fgs) and the [`Basic-Video-Chat-With-ForegroundServices`](../Basic-Video-Chat-With-ForegroundServices) sample
