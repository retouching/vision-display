# Threading and Folia

This page states the thread guarantees of the Vision Display API (`VisionDisplay`, `ScreenService`, `Screen`,
`Playback`, `FrameSink`, `FrameProducer` and the API events) across Spigot, Paper, Leaf and Folia.

## Calling the API

Every method of `VisionDisplay`, `ScreenService`, `Screen`, `Playback` and `FrameSink` is thread-safe and may be called
from any thread: a server thread, a Folia region thread, an asynchronous task or a thread owned by the calling plugin.

- Methods that start I/O or decoding (`Screen.setSource`, `Screen.clearSource`, `Screen.refresh`) return immediately
  without blocking the calling thread.
- `Screen.refresh()` returns a `CompletableFuture<Void>` that completes on a virtual thread. Never call `join()` or
  `get()` on that future from a server thread or a Folia region thread; attach a continuation with `whenComplete` or
  `thenAccept` and hop back to the required server scheduler if Bukkit state must be modified.
- `FrameSink.submit` and `FrameSink.submitIndexed` copy the input before returning and keep only the latest submitted
  frame. The calling plugin may submit frames from any thread without synchronising with the server tick.

## Custom frame producers

Vision Display invokes `FrameProducer.produce(FrameSink)` on a virtual thread, never on a server thread. The producer
may block while reading files, waiting on network I/O or sleeping between frames.

- An uncaught exception thrown by `produce` ends that custom source and fires `ScreenSourceErrorEvent`.
- A producer must respect thread interruption (`Thread.currentThread().isInterrupted()`) and return promptly when the
  screen is removed, the source is replaced or the plugin disables.

## Events

Listeners must never assume that an event runs on the main thread of the server.

| Event | Cancellable | Thread that fires the event |
|---|---|---|
| `ScreenCreateEvent` | yes | the thread that called `ScreenService.create` |
| `ScreenSourceChangeEvent` | yes | the thread that called `Screen.setSource` or `Screen.clearSource` |
| `ScreenRemoveEvent` | no | a dedicated asynchronous event thread |
| `ScreenViewerEnterEvent` | no | a dedicated asynchronous event thread |
| `ScreenViewerLeaveEvent` | no | a dedicated asynchronous event thread |
| `ScreenSourceErrorEvent` | no | a dedicated asynchronous event thread |
| `PlaybackEndEvent` | no | a dedicated asynchronous event thread |

- Events carry immutable values and `UUID` identifiers rather than live `Player`, `World` or `Entity` references.
- Vision Display dispatches non-cancellable events in order on a dedicated event thread so a slow listener never delays
  map packet delivery or server ticks.

## Folia region safety

Folia runs multiple region threads in parallel and has no single main thread. Reading or mutating a `Player`, `World`,
`Entity` or `Location` from a thread that does not own it causes runtime exceptions or corrupted state.

- Vision Display identifies worlds and players by `UUID` in every API signature (`ScreenGeometry`, `Screen.setSource`,
  `ScreenViewerEnterEvent`, `ScreenViewerLeaveEvent`).
- When a listener or a `CompletableFuture` continuation needs to access a `Player` on Folia, look up the player by
  `UUID` and schedule the access on that entity's scheduler (`player.getScheduler()`).
- When a listener or continuation needs to access a block or world location on Folia, schedule the access on the
  region scheduler for that location (`Bukkit.getRegionScheduler()`).
- Even for cancellable events (`ScreenCreateEvent`, `ScreenSourceChangeEvent`), the calling thread on Folia may belong
  to a region that does not own the target player or the world of the screen. Always hop to the owning entity or region
  scheduler before touching Bukkit objects.
- On Spigot, Paper and Leaf, `VisionDisplay.service()` and every API call follow the same contract: code written to be
  Folia-safe runs identically on all four platforms.

## Errors

| Exception | Thrown when | What the calling plugin does |
|---|---|---|
| `IllegalStateException` | The calling plugin calls `VisionDisplay.service()` before Vision Display enables or after it disables. | Declare `depend: [VisionDisplay]` in `plugin.yml` and read the service during or after `onEnable`. |
| `IllegalArgumentException` | A screen identifier, geometry, array length or palette index is invalid. | Validate arguments before calling the API; handle the failure without retrying with the same input. |
| `VisionDisplayException` | Loading, downloading or decoding a source fails asynchronously. | Handle the failure in the `CompletableFuture` returned by `Screen.refresh()` or listen to `ScreenSourceErrorEvent`. |
