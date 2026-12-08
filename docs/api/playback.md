# Playback

Animated GIFs and `.vf` videos expose transport controls through `Playback`, obtained from `Screen.playback()`. This
page covers starting, pausing, seeking, looping and handling `PlaybackEndEvent` using `ContentSource`, `Playback`,
`PlaybackState` and `PlaybackEndEvent`.

## Playing a `.vf` video

```java
screen.setSource(ContentSource.video(Path.of("plugins/MyPlugin/intro.vf")));
Playback playback = screen.playback();
playback.setLooping(false);
playback.play();
```

`ContentSource.video(Path)` opens and validates the `.vf` file off the server thread. Video playback starts
automatically once viewers are present and follows the looping flag embedded in the `.vf` header until `setLooping`
overrides it. While a global video has no viewers, no frames are decoded; playback position continues tracking the
monotonic clock and decoding resumes from the preceding key frame when a viewer enters view distance.

## Pausing and seeking

```java
Playback playback = screen.playback();
if (playback.state() == PlaybackState.PLAYING) {
    playback.pause();
    playback.seek(Duration.ofSeconds(10));
}
```

Every method of `Playback` is thread-safe and returns immediately without blocking a server thread. `seek(Duration)`
clamps positions past `duration()` to the end of the media and schedules key-frame reconstruction off the broadcast
thread. On a static source, `state()` remains `PlaybackState.STOPPED` and `duration()` returns `Duration.ZERO`. See the
Javadoc of `Playback` for the exact method contracts.

## Handling `PlaybackEndEvent`

```java
@EventHandler
void onPlaybackEnd(PlaybackEndEvent event) {
    service.screen(event.screenId()).ifPresent(screen -> {
        screen.playback().seek(Duration.ZERO);
        screen.playback().play();
    });
}
```

`PlaybackEndEvent` fires when a non-looping animated GIF or `.vf` video reaches its final frame. The event is
non-cancellable and may run off the server thread; listeners that touch Bukkit world or player state must dispatch back
to the owning region or player scheduler (see [threading.md](threading.md)).

## Errors

| Exception | Thrown when | What the calling plugin does |
|---|---|---|
| `IllegalArgumentException` | `Playback.seek(Duration)` receives a negative duration. | Validate that the target position is non-negative before calling `seek`. |
| `IllegalStateException` | `play()`, `pause()`, `seek(Duration)` or `setLooping(boolean)` is called after `Screen.remove()`. | Guard playback calls or remove references to the screen on `ScreenRemoveEvent`. |
| `InvalidVfException` (via `ScreenSourceErrorEvent`) | A `.vf` file fails validation, has mismatched dimensions or palette hash, or is truncated during playback. | Listen to `ScreenSourceErrorEvent`, log the failure and switch to a fallback source if required. |
| `SourceRefusedException` (via `ScreenSourceErrorEvent`) | An animated GIF exceeds `limits.max-gif-frames`, `limits.max-animation-memory` or `limits.max-total-memory`. | Reduce the GIF frame count or resolution, or pre-encode it as a `.vf` video. |
