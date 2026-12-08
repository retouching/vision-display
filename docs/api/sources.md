# Content sources

This guide sets global and per-player sources on a `Screen`, pushes frames through `CustomSource`, `FrameProducer` and
`FrameSink`, and submits pre-quantised frames using `MapPalette`.

## Global sources

```java
RenderOptions options = RenderOptions.builder()
        .fitMode(FitMode.FILL)
        .ditherMode(DitherMode.BAYER)
        .alphaThreshold(128)
        .build();
screen.setSource(ContentSource.image(Path.of("plugins/MyPlugin/map.png"), options));
```

- `Screen.setSource(ContentSource)` fires a cancellable `ScreenSourceChangeEvent` on the calling thread with an empty
  player `Optional`.
- The method returns immediately; reading, decoding and colour conversion run off the server thread.
- Every viewer without a per-player override switches to the new global source without re-spawning item frames.

## Per-player sources

A screen can show a different `ContentSource` to individual players identified by `UUID`.

```java
var avatarUrl = UrlTemplate.parse("https://cdn.example.com/avatars/{uuid}.png");
ContentSource personal = ContentSource.url(avatarUrl, Duration.ofMinutes(5), RenderOptions.defaults());
screen.setSource(playerId, personal);
```

Clear the override to return the player to the global source:

```java
screen.clearSource(playerId);
```

- `Screen.setSource(UUID, ContentSource)` and `Screen.clearSource(UUID)` fire a cancellable `ScreenSourceChangeEvent`
  on the calling thread with the target player `UUID`.
- The engine keeps a per-player override across disconnections until `clearSource(UUID)` or `screen.remove()`. The
  calling plugin owns its lifetime.
- An offline or out-of-range player triggers no decoding and allocates no pixel buffer until that player enters view
  distance.
- Two players assigned the same resolved source share one decoded frame buffer.
- `Screen.source(UUID)` returns the effective source for that player: the per-player override when present, or the
  global source otherwise.

## Custom sources

A plugin can push frames programmatically by passing a `FrameProducer` to `ContentSource.custom(FrameProducer)`.

```java
ContentSource custom = ContentSource.custom(sink -> {
    var frame = new BufferedImage(sink.width(), sink.height(), BufferedImage.TYPE_INT_ARGB);
    Graphics2D graphics = frame.createGraphics();
    graphics.setColor(Color.DARK_GRAY);
    graphics.fillRect(0, 0, frame.getWidth(), frame.getHeight());
    graphics.dispose();
    sink.submit(frame);
});
screen.setSource(custom);
```

- Vision Display invokes `FrameProducer.produce(FrameSink)` on a virtual thread, never on a server thread. The producer
  may block while waiting for external data or pacing frames.
- `FrameSink.submit(BufferedImage)` scales and quantises the image into the active map palette and keeps only the
  latest frame: a frame submitted before the previous one is broadcast replaces it without queuing.
- `FrameSink` is thread-safe and may be called from any thread. Submissions to a sink whose screen was removed or whose
  source was replaced are ignored.
- An exception thrown by `produce` ends the custom source and fires `ScreenSourceErrorEvent`.
- When the source is replaced, the screen is removed or Vision Display disables, Vision Display interrupts the virtual
  thread running `produce`. A long-running producer must check `Thread.currentThread().isInterrupted()` and exit
  promptly.

## Indexed frames

When the calling plugin renders directly in Minecraft map palette indices, `FrameSink.submitIndexed(byte[])` avoids
scaling and colour quantisation.

```java
byte fillIndex = palette.nearest(0xFF3366CC);
ContentSource custom = ContentSource.custom(sink -> {
    byte[] pixels = new byte[sink.width() * sink.height()];
    Arrays.fill(pixels, fillIndex);
    sink.submitIndexed(pixels);
});
screen.setSource(custom);
```

- Obtain the active `MapPalette` from `ScreenService.palette()`.
- `pixels` is row-major with length `sink.width() * sink.height()` (each map is 128 by 128 pixels).
- Every unsigned byte value must satisfy `palette.isValidIndex(Byte.toUnsignedInt(b))`. Indices 0 to 3 represent
  transparent pixels; indices from 4 to `palette.size() - 1` represent opaque colours.
- `submitIndexed` copies the array before returning so the calling plugin may reuse the buffer for the next frame.

## Listening to events

All seven API events extend Bukkit `Event`. See [threading.md](threading.md) for the thread on which each event fires.

- `ScreenCreateEvent` and `ScreenSourceChangeEvent` implement `Cancellable` and fire on the calling thread before state
  changes.
- `ScreenRemoveEvent`, `ScreenViewerEnterEvent`, `ScreenViewerLeaveEvent`, `ScreenSourceErrorEvent` and
  `PlaybackEndEvent` are non-cancellable and fire in order on a dedicated event thread.

## Errors

| Exception | Thrown when | What the calling plugin does |
|---|---|---|
| `IllegalStateException` | `setSource` or `clearSource` is called on a removed screen. | Stop mutating the `Screen` reference after `Screen.remove()` or `ScreenRemoveEvent`. |
| `IllegalArgumentException` | `FrameSink.submitIndexed` receives an array whose length does not equal `width() * height()`, or containing an unsigned byte outside `MapPalette.size()`. | Allocate `sink.width() * sink.height()` bytes and write only indices returned by `MapPalette.nearest(int)` or verified with `MapPalette.isValidIndex(int)`. |
| `VisionDisplayException` | Loading, decoding or running a source fails asynchronously. | Listen to `ScreenSourceErrorEvent` or handle the failure on the `CompletableFuture` returned by `Screen.refresh()`. |
