# Performance and load

A Minecraft server has 50 ms per tick, and the plugin sends map data to each viewer at every frame. These rules keep
the plugin within the tick time and the memory of the server.

This page holds the rules of the load (`P1` and the following), the budgets and the constants to tune, the path of
an image, the path of an encode, the code models, the measures, and the table of what holds each rule. Its words
are those of "The words" in [architecture.md](architecture.md). A deviation from a rule of this page exists only
once the owner agreed to it; it is then written in "Deviations" of [security.md](security.md).

## The threads

The one table of the threads, with what each runs and what it never does, is "The threads" of
[architecture.md](architecture.md). This page adds the size of each pool and of each queue.

| Thread | Count | Queue |
|---|---|---|
| clock thread | 1 | none |
| broadcast pool | `engine.broadcast-threads`, 2 in the design | a group at most once (P6) |
| video pool | `VIDEO_THREADS` | one task per open video at most (P15) |
| media pool | `engine.media-threads` | `MEDIA_QUEUE` loads (P18) |
| virtual threads | one per blocking operation | none: a semaphore per kind of work bounds them (P4) |
| events thread | 1 | `EVENT_QUEUE` events ([api.md](api.md), "Code of other plugins") |

`engine.media-threads` is a limit: its default and its ceiling are decided at the sketch of the lot that delivers it
("Limits" of [security.md](security.md)). The constants are in "Constants to tune".

## The rules

**P1. Never block a server thread.** A server thread has 50 ms for the whole game. There: no file or network I/O, no
decoding, no conversion, no `join()` nor `get()` on a future, no lock that a thread may hold during an I/O, a
decoding or a send. A server thread starts the work elsewhere and returns. A command answers when the future
completes, through `TaskScheduler`.

- `onEnable` and `onDisable` are the two exceptions: the server runs them once, outside the game loop. They read the
  small files of the plugin and wait for the executors within `SHUTDOWN_WAIT` ([platforms.md](platforms.md), "The
  life of the plugin").
- A reload of the settings, a write of `screens.yml` and the restoring of the screens leave the server thread: a
  virtual thread reads and writes the files ("The settings" and "The persisted screens" of
  [platforms.md](platforms.md)).

**P2. Never touch Bukkit state from another thread than its own.** On Folia a player belongs to the thread of its
region, and no other thread may read it. A position, a world or an online check is read on that thread, through
`TaskScheduler`, and copied into an immutable snapshot: a record of primitives and `UUID`s. The engine reads
snapshots only. No `Player`, `World`, `Entity` nor `Location` leaves the task that received it. The model is
"Reaching a server thread and coming back".

**P3. A hot path has an allocation budget.** A hot path is code that runs per pixel, per tile, per frame, or per
viewer and frame. Its budget depends on its level:

| Level | Runs | Budget |
|---|---|---|
| kernel | per pixel or per tile | nothing: no object, no boxing, no lambda, no `String.format`, no lock, no call through an interface. Measured: 0 B/op with the GC profiler of JMH |
| frame | once per group and frame | bounded, and shared by the viewers of the group: one `MapPatch` and one `byte[]` of the exact length per rectangle, because PacketEvents writes whole arrays. Nothing of the size of the screen, nothing per viewer |
| send | once per viewer and frame | what PacketEvents requires: one pooled buffer per packet, one array that holds them, one task on the event loop. No `byte[]`, no copy of pixels, no collection |

- The three levels share four bans: no stream, no exception thrown, no log line, no contended lock. What would be
  a log line increments a counter.
- A kernel is a `static` method, or a method of a `final` class. It takes arrays, offsets and lengths, and writes
  into an array or a `long` of the caller.
- A kernel works on the `byte[]` canvas and the `long[]` dirty sets described in
  [architecture.md](architecture.md) ("The canvas and the dirty sets"), and copies with `System.arraycopy`.
- The bounds are checked once, before the loop, with `Objects.checkFromIndexSize`.
- A variant (a dither mode, a fit mode) is chosen outside the loop: one loop per variant, never a test per pixel.
- No kernel relies on escape analysis to remove an allocation: the allocation is absent from the source.

Write:

```java
static long changedTiles(byte[] canvas, byte[] frame, int mapOffset) {
    Objects.checkFromIndexSize(mapOffset, MAP_BYTES, canvas.length);
    Objects.checkFromIndexSize(mapOffset, MAP_BYTES, frame.length);

    long changed = 0;

    for (int tile = 0; tile < TILES_PER_MAP; tile++) {
        int from = mapOffset + tile * TILE_BYTES;
        int to = from + TILE_BYTES;

        if (Arrays.mismatch(canvas, from, to, frame, from, to) >= 0) {
            System.arraycopy(frame, from, canvas, from, TILE_BYTES);
            changed |= 1L << tile;
        }
    }

    return changed;
}
```

Never:

```java
List<TileChange> changes = IntStream.range(0, TILES_PER_MAP)
        .filter(tile -> differs(canvas, frame, tile))
        .mapToObj(tile -> new TileChange(tile, copyTile(frame, tile)))
        .toList();
```

**P4. Every queue, buffer and cache has a limit.** A structure without a bound grows with the load until the heap
is full.

- No queue of frames exists per viewer. A late viewer keeps a dirty set and receives the current canvas, never the
  frames it missed: a slow client costs a fixed amount of memory.
- A pushed source has one pending frame, never a queue. `FrameSink.submitIndexed` copies the frame into the pending
  buffer of the source, in tile order; the buffer is allocated once, at the size of the screen. A `ReentrantLock`
  is held for the time of the copy, then the group is scheduled. A frame submitted before the previous one was
  applied replaces it. `FrameSink.submit(BufferedImage)` copies the pixels into a pending `int[]` in the same way,
  and at most one conversion per source runs on the media pool.
- An executor of platform threads is a `ThreadPoolExecutor` built by hand, with an `ArrayBlockingQueue` and
  `ThreadPoolExecutor.AbortPolicy`. Never `Executors.newFixedThreadPool`, `newCachedThreadPool`,
  `newSingleThreadExecutor` nor `newScheduledThreadPool`, whose queues have no bound; never `CallerRunsPolicy`,
  which would run the task on the thread that submits it, a server thread included. A rejected task fails its load
  with `SourceLoadException`.
- Virtual threads have no bound of their own. Each kind of blocking work first takes a permit of a `Semaphore`,
  with `tryAcquire` and the deadline of the work.
- A cache states its bound in bytes, its eviction order, and what happens to an entry in use.
- The queue of the events thread and what happens when it is full are in [api.md](api.md) ("Code of other
  plugins").
- Every bound has a line in "Limits" of [security.md](security.md) or in "Constants to tune".

**P5. Never write to a viewer that cannot take it.** A slow client costs a fixed amount of memory, on the server and
in Netty. Before a send, the group asks two things, in this order.

- The transport says whether the viewer is writable. The answer is `Channel.isWritable()` of Netty, on the channel
  that PacketEvents gives for the player ([platforms.md](platforms.md), "PacketEvents"). Never
  `ChannelHelper.isOpen`, which is true for a slow client as well. A connection outside the play state is not
  writable.
- The byte budget of the viewer says how many rectangles leave.
  - The unit is the byte of map data and of packet header, before compression: a rectangle costs
    `width × height + MAP_PACKET_OVERHEAD`.
  - The bucket holds one second of `engine.bandwidth-per-viewer`, and never less than one whole map packet.
  - The bucket is refilled from the ticker when it is read: no timer, no thread.
  - A frame is never all or nothing. The rectangles that fit leave, whole; the tiles of the others stay dirty and
    leave with a later frame.
- A late viewer is served in turn: the merge of its dirty set starts at the map after the last map it received, so
  that no map is always served last.
- All viewers share a second budget, in bytes per second for the whole server: one token bucket read by every
  broadcast thread, an `AtomicLong`. A send takes from the bucket of the viewer, then from the shared one. When the
  shared one is empty, the rectangles stay dirty.
- A viewer that is not writable, or whose budget is empty, is paused ([architecture.md](architecture.md), "The life
  of a viewer").

The models are "The byte budget" and "Sending a frame to the viewers of a group".

**P6. One group, one thread at a time.** The canvas, the viewers, the dirty sets, the budgets and the counters of a
group are confined to its turn on a broadcast thread, so none of them needs a lock.

- Everything that comes from another thread (a join, a quit, a change of viewer state, `setSource`, a pushed frame,
  the result of a load, a request for statistics) posts a command to the group and returns. The turn applies the
  commands first.
- A command about a viewer is kept per viewer, and the last one wins: the commands that wait never outnumber the
  viewers.
- A group is queued at most once. A turn asked while the group runs makes it run once more after the current turn;
  a group that is late is never queued twice.
- The exclusion is one `AtomicInteger` with four states, in the model "The turn of a group". Its atomic operations
  also make the canvas written by one thread visible to the next one.
- A turn catches `RuntimeException`, so that a failure never ends a broadcast thread. What the handler does with
  it is in [java.md](java.md) ("Where an exception ends").
- The clock thread parks (`LockSupport.parkNanos`) until the earliest due time, and is woken when a group starts to
  play. Without a group that plays it does not wake. It never touches a canvas.
- No lock is held during a send, an I/O or a call into the code of another plugin.
- The code of another plugin never runs on the clock thread, on a broadcast thread, on the video pool nor on the
  media pool: events leave through the events thread ([api.md](api.md), "Code of other plugins").

**P7. Virtual threads carry blocking I/O only.** A virtual thread that computes holds its carrier, and the carriers
are as few as the cores.

- CPU work runs on the media pool or on the video pool.
- A virtual thread calls `HttpClient` and `java.nio.file` only. Never `ImageIO`, never a library that locks with
  monitors.
- Virtual threads are never pooled: one named executor starts one thread per task (P8).
- From Java 21 to 23, a `synchronized` block pins the carrier during a blocking call. Java 24 removed that limit,
  and the same jar runs on both. The project therefore writes no `synchronized`, method or block: a lock is a
  `ReentrantLock` ("State" of [java.md](java.md)).
- A read of a local file holds its carrier too. File reads go on virtual threads to stay off the other pools, and a
  `Semaphore` of `MAX_FILE_READS` permits bounds them.
- No asynchronous stage runs without its executor: `supplyAsync(task, executor)` and
  `thenApplyAsync(step, executor)`. Never `supplyAsync(task)`, `thenApplyAsync(step)` nor `parallelStream()`, which
  run on the common pool of the server.

**P8. Every blocking call has a timeout.** A wait without an end keeps a thread, and at disable it keeps the server.

- Every `await`, `tryAcquire`, `poll` and `get` takes a duration. A future of a load ends with `orTimeout`.
- Every thread and executor the plugin starts has a name (`VisionDisplay-clock`, `VisionDisplay-broadcast-1`), is
  created at enable and is stopped at disable. No thread of the plugin runs after the plugin is disabled.
- One `HttpClient` serves the whole plugin. It is built at enable with the executor of the virtual threads and a
  connect timeout (S4, [security.md](security.md)).
- An executor and the `HttpClient` are never closed with `close()` nor held by a try-with-resources: `close()`
  waits without a bound. At disable each one receives `shutdownNow()`, then one bounded wait shared by all of them
  (`SHUTDOWN_WAIT`), then one `WARNING` that names what still runs. The model is "Stopping an executor" in
  [java.md](java.md); the order of the steps of `onDisable` is in [platforms.md](platforms.md) ("The life of the
  plugin").
- Every virtual thread is started by the one `Executors.newThreadPerTaskExecutor` of the engine, built on the
  factory `Thread.ofVirtual().name("VisionDisplay-io-", 1).factory()`. Never `Thread.startVirtualThread`: such a
  thread has no name and is never stopped.

**P9. Decode once and share.** One download, one decoding and one conversion serve every viewer of the same
resolved source.

- Inside a screen, the viewers with the same resolved source share one group, so one canvas. Between screens, the
  cache of `media` shares the download and the conversion. The key of that cache is in "The flow of a frame" of
  [architecture.md](architecture.md).
- The canvas of a group is the only copy of its indexed frame. Neither the downloaded bytes nor the `BufferedImage`
  outlive the conversion.
- A URL source keeps its validators (`ETag`, `Last-Modified`) and the hash of its last body, so that an unchanged
  answer is not decoded again (P16).
- The groups live in a `ConcurrentHashMap`. The function given to `computeIfAbsent`, `compute` or `merge` only
  builds a small object: it loads nothing, waits for nothing, completes no future and never touches the same map.
  The load starts at the first turn of the group.
- A table of loads holds the future, never the work: the model is "One load per key".
- A source whose group would pass the limit on the memory of the canvases is refused with
  `SourceRefusedException` ("The budgets").

Write:

```java
ContentGroup group = groups.computeIfAbsent(key, groupFactory::create);
group.post(new AddViewer(viewerId));
```

Never:

```java
ContentGroup group = groups.get(key);

if (group == null) {
    group = new ContentGroup(key, loader.load(key).join());
    groups.put(key, group);
}
```

**P10. Validate a size before allocating for it.** A size read from an image header, a GIF or a `.vf` file is
compared to its limit before any buffer is created, with exact arithmetic (`Math.multiplyExact`,
`Math.toIntExact`). The model is "Checking a size before allocating" in [security.md](security.md); the caps on
images, GIF frames, animations and `.vf` blocks are in "Limits" of the same page. `OutOfMemoryError` is never
caught ([java.md](java.md), "Where an exception ends").

**P11. A screen without a viewer decodes nothing, downloads nothing and sends nothing.**

- A group without a viewer stops refreshing at once and is destroyed after `GROUP_GRACE`.
- A global video without a viewer decodes nothing: its position is computed from the ticker when a viewer returns,
  and decoding starts again from the previous key frame.
- A player in a world without a screen has no sampling task. The task starts at the join or at the change of world,
  and never from `PlayerMoveEvent`, which fires for every movement of every player.
- The sampling has two cadences: every `FAR_SAMPLE_TICKS` for a player with no screen within the view distance plus
  `SAMPLE_MARGIN_BLOCKS`, every `NEAR_SAMPLE_TICKS` otherwise.
- The distance and the side of the screen are computed when a sample arrives, never at each frame. A change of
  state alone (enter, pause, resume, leave) is posted to the group.
- A viewer enters at the view distance and leaves `LEAVE_HYSTERESIS_BLOCKS` farther, so a player who stands on the
  line does not enter and leave at each sample.
- Without a group that plays, the clock thread stays parked (P6).

**P12. One bundle per viewer and frame.** The client applies a bundle in one tick, so a frame never shows half
drawn.

- Dirty tiles are merged into rectangles, one map packet per rectangle. The viewers of a group that are up to date
  share one merge result and one `Transport.prepare`.
- The merge works map by map: the dirty set of a map is one `long` (8 × 8 tiles), and a rectangle never crosses a
  map.
- The cost model: a map packet costs `MAP_PACKET_OVERHEAD` bytes of header and one pass of the compressor of the
  connection; a clean tile inside a rectangle costs 256 bytes. A rectangle therefore never covers a clean tile to
  save a packet. One exception: a map that would give more than `MAX_RECTANGLES_PER_MAP` rectangles is sent as the
  bounding rectangle of its dirty tiles.
- The client refuses a bundle of more than 4,096 packets. The transport closes a bundle at `MAX_BUNDLE_PACKETS`
  and opens the next one in the same task. With `MAX_RECTANGLES_PER_MAP`, a screen of 256 maps or fewer never needs
  a second bundle.
- The transport encodes on the broadcast thread and writes on the event loop of the viewer, in one task: every
  packet of the bundle is written, then the connection is flushed once.
- The packets are written with the silent methods of PacketEvents, which skip the PacketEvents listeners of every
  plugin. A buffer that the transport encoded is always handed to PacketEvents, which releases it.

The model is "The transport".

**P13. Time comes from the ticker.** Scheduling reads the injected `Ticker` (`long nanos()`): `System::nanoTime` in
production, `ManualTicker` in the tests. Never `System.currentTimeMillis()` nor `Instant.now()` to schedule: the
wall clock jumps.

- The position of a source is computed from the elapsed time, so a loop that is late catches up and never drifts.
- Catching up never sends the frames in between. A source of whole frames (an image, a decoded GIF) jumps to the
  frame of the instant. A source of deltas (a `.vf` file) applies every delta up to the instant, ORs their masks,
  and sends once.
- A group sends at most `engine.max-fps` times per second, 20 in the design.

**P14. A kernel ships with its benchmark, an optimisation with its numbers.**

- Every kernel has a JMH benchmark and an allocation test from its first commit, on the simple implementation,
  which is the reference. Their form is in [tests.md](tests.md) ("Benchmarks"); the list of the kernels is in
  "Measured".
- A change of a kernel runs its benchmark before the first edit and after the last one, on the same machine, and
  puts both lines in "Measured".
- A change that is more than 5 % slower beyond the measurement error, or that allocates more bytes per call, is not
  committed without the owner.
- A change made for speed that shows no gain is dropped: the simple code stays.

**P15. A pulled provider never works on the broadcast thread.** Reading a file blocks and inflating zstd computes:
neither belongs to a broadcast thread.

- A pulled provider keeps a read-ahead of decoded frames in delta form (a mask and the tiles it names):
  `READ_AHEAD_FRAMES` slots, allocated once and reused.
- A task of the video pool fills the slots. One video has at most one such task queued.
- The broadcast thread copies the tiles of a filled slot to the canvas and ORs its mask into the dirty sets.
- When the slot of a due frame is not filled, the group keeps its canvas, counts an underrun and tries again at its
  next turn. It never waits.
- A seek and the return of a viewer are requests to the video pool.

The method that the broadcast thread calls:

```java
/**
 * Applies every frame due at {@code positionNanos} to {@code canvas} and ORs their masks into {@code dirty}.
 * Never blocks and never reads a file.
 *
 * @return false when a due frame is not decoded yet; the canvas then holds the last frame applied
 */
boolean advance(long positionNanos, byte[] canvas, long[] dirty);
```

**P16. A whole frame is compared before it is sent.** A frame that arrives whole (an image, a refresh of a URL, a
frame of a `FrameSink`) mostly repeats the canvas.

- The frame is compared to the canvas tile by tile, with `Arrays.mismatch` on ranges, and copied where it differs.
  Only the tiles that differ are marked: the kernel is the one shown in P3.
- A frame equal to the canvas marks nothing and sends nothing.
- Before that, the body of a URL whose hash equals the hash of the previous body is not decoded.
- A key frame of a `.vf` file is a whole frame for this rule: the viewers that are up to date receive the tiles
  that differ, nothing more.
- Every tile is marked in three cases only: a viewer that enters, a seek, a reset of the source.

**P17. An animation in memory is stored as deltas.** A decoded GIF kept as whole frames takes the size of the
screen for each frame, and each replay would compare them again.

- A decoded GIF is kept in the form of a decompressed `.vf` block: the first frame whole, then for each frame its
  mask and the tiles that changed, the step from the last frame back to the first included.
- The masks are computed once, at decoding. Playing copies tiles and ORs masks; it never compares.
- The bytes of that stored form are the ones that S17 bounds: the limit on the memory of one animation is checked
  while decoding, next to the bound on the number of frames (S17 and "Limits", [security.md](security.md)). Its
  key and its value are decided at the sketch of lot 9.

**P18. The media pool yields to the game.** A decoding that takes every core delays the tick.

- Its threads are platform threads, daemon, one priority step under the normal one.
- Its queue holds `MEDIA_QUEUE` loads. When it is full, the load fails with `SourceLoadException`; a source that
  refreshes tries again at its next refresh. Never `CallerRunsPolicy` (P4).
- Decoding is also bounded in memory: before it allocates, a decoding takes as many permits as the image has pixels
  from a `Semaphore` of `DECODE_PERMIT_FACTOR × limits.max-image-pixels` permits.

The model is "The media pool".

**P19. A `.vf` file is read in bounded memory.** The memory of an open video never depends on its length.

- An open video costs its zstd window (8 MiB at most, by the format), one buffer of compressed bytes
  (`VF_READ_BUFFER`) and its read-ahead slots, all allocated once, when the video is opened. The Javadoc of the
  reader states that sum.
- The file is read with positional `FileChannel.read`.
- Never `FileChannel.map`: a file truncated or replaced under a mapping stops the JVM, and a mapping cannot be
  released on demand.
- Never `Files.readAllBytes` on a video, never one `read()` per byte.
- If the zstd library cannot inflate as a stream, the block limit of the format (64 MiB) becomes the memory of an
  open video. The owner settles that before lot 9 writes `docs/vf/format.md`.

**P20. A player who quits leaves no state behind.** State kept for a player who left grows until the server
restarts.

- At a quit, the engine drops everything keyed by the player: the sampling task, the snapshot, the viewer state in
  each group, the dirty sets and the byte budget.
- One entry remains, on purpose: a per-player source stays until `clearSource` or the removal of the screen
  ([api.md](api.md)). It costs one entry of a table and no decoding: the group of an offline player is destroyed
  after `GROUP_GRACE` like any other.
- A task or a load that ends after the quit checks that the player is still tracked before it stores anything.
- The sampling task is cancelled through the `Cancellable` that `TaskScheduler` returned: at the quit, at a change
  of cadence, and at disable.

**P21. A late result is dropped.** A load that ends after the source changed would show the old content, and for a
per-player source the content of another player.

- Each change of source and each refresh takes the next generation number of its group.
- A load carries the generation it was started for. Its result is posted to the group, and the turn applies it only
  when that number is still the current one.
- `CompletableFuture.cancel` does not stop running work. Work that must stop is submitted to an `ExecutorService`
  and stopped through its `Future`, or checks the generation between two steps.

In the turn of the group:

```java
private void applyLoaded(long generation, IndexedFrame frame) {
    if (generation != currentGeneration) {
        return;
    }

    apply(frame);
}
```

## The budgets

A limit is a bound that the administrator sets in `config.yml`; a constant is an internal value. The limits, their
keys, their defaults, their ceilings and what happens when one is reached are in "Limits" of
[security.md](security.md). This page writes no value of a limit beyond the defaults of the design: every other
value is decided at the sketch of the lot that delivers the limit.

| Budget | Bound by | Rule |
|---|---|---|
| sends per group and second | `engine.max-fps`, 20 in the design | P13 |
| bytes per viewer and second, before compression | `engine.bandwidth-per-viewer`, 2 MB in the design, tuned after the measures of lot 11 | P5 |
| bytes for all viewers and second, before compression | a limit proposed at the sketch of lots 3 and 11 | P5 |
| memory of the canvases | a limit proposed at the sketch of lots 3 and 11 | P9 |
| memory of one animation | a limit whose key and value are decided at the sketch of lot 9 | P17 |
| pixels being decoded at once | `DECODE_PERMIT_FACTOR × limits.max-image-pixels` | P18 |
| memory of one open video | the bounds of the `.vf` format, `READ_AHEAD_FRAMES`, `VF_READ_BUFFER` | P19 |
| threads | "The threads" | P4, P18 |

A canvas costs 16,384 bytes per map: 2,359,296 bytes for a screen of 16 × 9 maps. With a per-player source, each
player has a canvas of its own for that screen, which is why the memory of the canvases has a limit.

### Constants to tune

A constant of this table is a starting value. It lives in the class that owns the concept, it is measured at the lot
named, and its line changes in the commit that changes the value, with the numbers in "Measured".

| Constant | Starting value | What it bounds | Tuned by | Lot |
|---|---|---|---|---|
| `MAX_BUNDLE_PACKETS` | 2,048 | the packets of one bundle | the in-game check of a 16 × 9 screen that shows noise | 5 |
| `MAX_RECTANGLES_PER_MAP` | 8 | the rectangles of one map in one frame | `TileMergeBenchmark`, then the in-game measure | 3, 11 |
| `MAP_PACKET_OVERHEAD` | 24 bytes | the header counted for one map packet | the size of an encoded packet, read in a unit test of the transport | 5 |
| `MAX_IDLE_MILLIS` | 60,000 | the time for which a byte budget refills at once | not tuned: it keeps the refill from overflowing | 3 |
| `VIDEO_THREADS` | 1 | the threads of the video pool | `VfReadBenchmark` and the underruns counted in game | 9 |
| `READ_AHEAD_FRAMES` | 4 | the decoded frames ahead of a video | the same | 9 |
| `VF_READ_BUFFER` | 64 KiB | the compressed bytes read at once from a `.vf` file | `VfReadBenchmark` | 9 |
| `NEAR_SAMPLE_TICKS` | 4 | the sampling period of a player near a screen | the in-game measure | 5, 11 |
| `FAR_SAMPLE_TICKS` | 40 | the sampling period of a player far from every screen | the in-game measure | 5, 11 |
| `SAMPLE_MARGIN_BLOCKS` | 16 | the distance beyond the view distance within which a player is near | the in-game measure | 5, 11 |
| `LEAVE_HYSTERESIS_BLOCKS` | 8 | the distance between the line where a viewer enters and the line where it leaves | the in-game measure | 5, 11 |
| `PLANE_HYSTERESIS_BLOCKS` | 0.5 | the distance behind the screen plane before an active viewer pauses, preventing flicker on the plane | the in-game measure | 11 |
| `GROUP_GRACE` | 30 s | the life of a group without a viewer | the in-game measure | 3, 11 |
| `MEDIA_QUEUE` | 64 | the loads that wait for the media pool | the in-game measure | 4, 11 |
| `DECODE_PERMIT_FACTOR` | 2 | the pixels being decoded at once, in multiples of `limits.max-image-pixels` | the heap used by the tests of `media` | 4 |
| `MAX_FILE_READS` | 4 | the file reads that run at once | the in-game measure | 4, 11 |
| `COLOUR_BITS` | 7 per channel | the size of the colour table, 2 MiB | `ConvertBenchmark` | 4 |
| `SHUTDOWN_WAIT` | 2 s | the wait for the threads of the plugin at disable | the delay of the watchdog of the server | 5 |
| `LOAD_TIMEOUT` | at the sketch of lot 4 | the time of one load of a local file | the sketch of lot 4 | 4 |
| `EVENT_QUEUE` | at the sketch of lot 5 | the events that wait for the events thread | the sketch of lot 5 | 5 |
| `ENCODE_QUEUE_FACTOR` | 2 | the frames that wait between conversion and writing in `cli`, in multiples of its threads | the heap used by an encode | 10 |

## The path of an image

From the bytes of a file to an indexed frame, on the media pool. The choice of the reader and the checks of the
content are in [security.md](security.md) (S5, S6 and "Decoding an image").

1. **Dimensions first.** The reader gives the width and the height (`ImageReader.getWidth(0)`, `getHeight(0)`)
   before any pixel. An image at least twice the target on both axes is decoded smaller, with
   `ImageReadParam.setSourceSubsampling`.
2. **No disk cache.** The bytes are read from memory, through the reader that `media` picks: the calls of
   `ImageIO` that are never made are in S5 and S6.
3. **Pixels by rows.** `image.getRGB(0, y, width, 1, row, 0, width)` fills an `int[]` that is reused. Never
   `getRGB(x, y)` per pixel, never a `Color`.
4. **Scale before converting.** The scaling loops are written by hand on `int[]` rows: an area average to reduce, a
   bilinear filter to enlarge. Never `Image.getScaledInstance`, never a second `BufferedImage` per step.
5. **One colour table per palette.** The table is built once per palette, on the media pool, at the first
   conversion, and is shared. It is never built on a server thread nor per image. A pixel is one read:
   `table[r7 << 14 | g7 << 7 | b7]`. The nearest colour in Oklab is computed when the table is built, nowhere else.
   The `cli` compares two colours of the palette, for the lossy delta, through a table of 256 × 256.
6. **One loop per dither mode.** The mode is chosen once per frame. The Bayer matrix is `static final`; the error
   rows of Floyd-Steinberg are two `int[]` that are reused.
7. **Nothing outlives the conversion but the indexed frame.**

Write:

```java
static void convertRow(int[] argb, int width, byte[] table, byte[] out, int outOffset) {
    Objects.checkFromIndexSize(0, width, argb.length);
    Objects.checkFromIndexSize(outOffset, width, out.length);

    for (int x = 0; x < width; x++) {
        int pixel = argb[x];

        if ((pixel >>> 24) < ALPHA_THRESHOLD) {
            out[outOffset + x] = TRANSPARENT;
        } else {
            int index = ((pixel >> 17) & 0x7F) << 14 | ((pixel >> 9) & 0x7F) << 7 | ((pixel >> 1) & 0x7F);
            out[outOffset + x] = table[index];
        }
    }
}
```

Never:

```java
out[y * width + x] = palette.nearest(new Color(image.getRGB(x, y), true));
```

## The path of an encode

The `cli` turns a video into a `.vf` file outside the game server (lot 10). The memory of an encode never depends on
the length of the video.

- The `rgb24` output of FFmpeg is read frame by frame into buffers that are reused:
  `readNBytes(buffer, 0, frameBytes)`.
- The error stream of FFmpeg is always drained, on its own virtual thread: a full pipe that nothing reads blocks
  the process. What is kept of it is in [security.md](security.md) (S10).
- The frames are converted in parallel and written in order by one thread. The queue between the two holds
  `ENCODE_QUEUE_FACTOR × threads` frames; a full queue makes the reader of FFmpeg wait.

## Code models

Each model follows the rules of [java.md](java.md), "Blank lines" included.

### Reaching a server thread and coming back

The tracker keeps the `Cancellable` of each sampling task, so that P20 holds:

```java
void track(UUID playerId) {
    Cancellable sampling =
            scheduler.runForPlayerRepeating(playerId, view -> record(playerId, view), NEAR_SAMPLE_TICKS);
    samplings.put(playerId, sampling);
}

void forget(UUID playerId) {
    Cancellable sampling = samplings.remove(playerId);

    if (sampling != null) {
        sampling.cancel();
    }

    snapshots.remove(playerId);
}

private void record(UUID playerId, PlayerView view) {
    if (samplings.containsKey(playerId)) {
        snapshots.put(playerId, PlayerSnapshot.of(view));
    }
}
```

Never: this reads Bukkit state off its thread and keeps a `Player` after the task (P2).

```java
Player player = Bukkit.getPlayer(playerId);
broadcast.execute(() -> group.cull(player.getLocation()));
```

### Loading off the server threads

Inside `media`. `IndexedFrame` is internal: a future of the API never exposes it.

```java
CompletableFuture<IndexedFrame> load(ImageSource source) {
    return CompletableFuture.supplyAsync(() -> files.readBounded(source.file(), limits.maxFileBytes()), ioExecutor)
            .thenApplyAsync(bytes -> converter.convert(bytes, source.options()), mediaExecutor)
            .orTimeout(LOAD_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
}

void start(ImageSource source, long generation) {
    load(source).whenCompleteAsync((frame, failure) -> group.loaded(generation, frame, failure), ioExecutor);
}
```

- `readBounded` refuses a file over its limit before it reads it (P10). A `.vf` file is never read whole (P19).
- `orTimeout` ends the wait, never the work. The tasks check `Thread.interrupted()` between two rows, and the
  group cancels them when it is destroyed (P21).
- A stage added after `orTimeout` is an `...Async` stage on an executor of the plugin: the timeout completes the
  future on a thread of the JDK.
- Every future ends with a stage that routes its failure. `group.loaded` posts a command (P6); the turn drops a
  late result (P21) and turns a failure into the error of the source ([api.md](api.md)).

### One load per key

One load serves every caller of the same key. The table holds the future, never the work:

```java
CompletableFuture<IndexedFrame> frame(FrameKey key) {
    CompletableFuture<IndexedFrame> created = new CompletableFuture<>();
    CompletableFuture<IndexedFrame> existing = loads.putIfAbsent(key, created);

    if (existing != null) {
        return existing;
    }

    load(key).whenCompleteAsync((frame, failure) -> complete(key, created, frame, failure), mediaExecutor);

    return created;
}
```

Never: the download runs inside the table, holds one of its bins and blocks the other keys of that bin.

```java
CompletableFuture<IndexedFrame> frame(FrameKey key) {
    return CompletableFuture.completedFuture(frames.computeIfAbsent(key, this::download));
}
```

### The turn of a group

```java
/** Queues the turns of one group. {@link #schedule()} may be called from any thread. */
final class GroupTurn implements Runnable {
    private static final int IDLE = 0;
    private static final int QUEUED = 1;
    private static final int RUNNING = 2;
    private static final int RUNNING_AGAIN = 3;

    private final AtomicInteger state = new AtomicInteger(IDLE);
    private final Executor broadcast;
    private final ContentGroup group;
    private final Ticker ticker;

    GroupTurn(Executor broadcast, ContentGroup group, Ticker ticker) {
        this.broadcast = broadcast;
        this.group = group;
        this.ticker = ticker;
    }

    void schedule() {
        while (true) {
            int current = state.get();

            if (current == QUEUED || current == RUNNING_AGAIN) {
                return;
            }

            int next = current == IDLE ? QUEUED : RUNNING_AGAIN;

            if (state.compareAndSet(current, next)) {
                if (next == QUEUED) {
                    broadcast.execute(this);
                }

                return;
            }
        }
    }

    @Override
    public void run() {
        state.set(RUNNING);

        try {
            group.turn(ticker.nanos());
        } catch (RuntimeException failure) {
            group.fail(failure);
        } finally {
            if (!state.compareAndSet(RUNNING, IDLE)) {
                state.set(QUEUED);
                broadcast.execute(this);
            }
        }
    }
}
```

Never: the flag is cleared when the turn starts, so a second thread enters the group while the first one works.

```java
void schedule() {
    if (queued.compareAndSet(false, true)) {
        broadcast.execute(this);
    }
}

@Override
public void run() {
    queued.set(false);
    group.turn(ticker.nanos());
}
```

### The byte budget

```java
/** A token bucket in bytes. Its two fields that change are confined to the turn of its group. */
final class ByteBudget {
    private static final long MAX_IDLE_MILLIS = 60_000;

    private final long bytesPerSecond;
    private final long capacity;
    private long available;
    private long refilledAtNanos;

    ByteBudget(long bytesPerSecond, long nowNanos) {
        this.bytesPerSecond = bytesPerSecond;
        this.capacity = Math.max(bytesPerSecond, MAP_BYTES + MAP_PACKET_OVERHEAD);
        this.available = capacity;
        this.refilledAtNanos = nowNanos;
    }

    boolean tryTake(int bytes, long nowNanos) {
        refill(nowNanos);

        if (bytes > available) {
            return false;
        }

        available -= bytes;

        return true;
    }

    private void refill(long nowNanos) {
        long elapsedMillis = (nowNanos - refilledAtNanos) / 1_000_000;

        if (elapsedMillis <= 0) {
            return;
        }

        long refill = Math.min(elapsedMillis, MAX_IDLE_MILLIS) * bytesPerSecond / 1_000;

        available = Math.min(capacity, available + refill);
        refilledAtNanos += elapsedMillis * 1_000_000;
    }
}
```

Never: the whole frame or nothing. A screen of 16 × 9 maps weighs more than one second of the default budget, so
this viewer would never receive it.

```java
if (!transport.isWritable(viewer.id()) || !viewer.budget().tryTake(frameBytes, nowNanos)) {
    return;
}
```

### Sending a frame to the viewers of a group

In `core`, on the broadcast thread, for the viewers that are up to date. `prepare` runs once for the group, `send`
once per viewer ([architecture.md](architecture.md), "The patch and the transport"):

```java
private void sendShared(List<MapPatch> patches, long nowNanos) {
    PreparedPatches prepared = transport.prepare(patches);

    try {
        for (ViewerState viewer : upToDate) {
            sendTo(viewer, patches, prepared, nowNanos);
        }
    } finally {
        prepared.close();
    }
}

private void sendTo(ViewerState viewer, List<MapPatch> patches, PreparedPatches prepared, long nowNanos) {
    if (!transport.isWritable(viewer.id())) {
        viewer.keepDirty(patches, 0);
        return;
    }

    int count = affordable(viewer.budget(), patches, nowNanos);

    if (count > 0) {
        counters.sent(transport.send(viewer.id(), prepared, 0, count));
    }
    if (count < patches.size()) {
        viewer.keepDirty(patches, count);
    }
}

private int affordable(ByteBudget budget, List<MapPatch> patches, long nowNanos) {
    int count = 0;

    while (count < patches.size() && budget.tryTake(costOf(patches.get(count)), nowNanos)) {
        count++;
    }

    return count;
}

private static int costOf(MapPatch patch) {
    return patch.width() * patch.height() + MAP_PACKET_OVERHEAD;
}
```

- `keepDirty(patches, from)` adds the tiles of the rectangles from `from` to the dirty set of the viewer, which
  then leaves the shared set.
- A late viewer goes through the same `sendTo`, with the patches of its own dirty set.
- The budget shared by all viewers (P5) is taken in `affordable`, after the budget of the viewer. Its form is fixed
  at the sketch of lot 3.

### The transport

In `backends/bukkit`. The first transport builds the wrappers in `prepare` and encodes them per viewer in `send`.
`MapPackets` is its `PreparedPatches`: one wrapper per patch, the delimiter of a bundle and the bytes of each patch.
The names of PacketEvents used here are in "To confirm"; the test of the play state joins `isWritable` once its
accessor is confirmed.

```java
@Override
public boolean isWritable(UUID viewer) {
    User user = users.get(viewer);

    return user != null && ((Channel) user.getChannel()).isWritable();
}

@Override
public int send(UUID viewer, PreparedPatches prepared, int from, int count) {
    User user = users.get(viewer);

    if (user == null) {
        return 0;
    }

    MapPackets packets = (MapPackets) prepared;
    Object channel = user.getChannel();
    Object[] buffers = encode(packets, channel, from, count);

    ChannelHelper.runInEventLoop(channel, () -> writeAndFlush(channel, buffers));

    return packets.byteCount(from, count);
}

private Object[] encode(MapPackets packets, Object channel, int from, int count) {
    int bundles = (count + MAX_BUNDLE_PACKETS - 1) / MAX_BUNDLE_PACKETS;
    Object[] buffers = new Object[count + 2 * bundles];
    int next = 0;

    for (int start = 0; start < count; start += MAX_BUNDLE_PACKETS) {
        int end = Math.min(count, start + MAX_BUNDLE_PACKETS);

        buffers[next++] = encode(packets.delimiter(), channel);
        for (int index = start; index < end; index++) {
            buffers[next++] = encode(packets.wrapper(from + index), channel);
        }
        buffers[next++] = encode(packets.delimiter(), channel);
    }

    return buffers;
}

private Object encode(PacketWrapper<?> wrapper, Object channel) {
    return protocol.transformWrappers(wrapper, channel, true)[0];
}

private void writeAndFlush(Object channel, Object[] buffers) {
    for (Object buffer : buffers) {
        protocol.writePacketSilently(channel, buffer);
    }

    ChannelHelper.flush(channel);
}
```

Never: one flush, one task on the event loop and one round of packet listeners per packet, and a bundle that the
packets of the server can split.

```java
user.sendPacket(new WrapperPlayServerBundle());

for (MapPatch patch : patches) {
    user.sendPacket(mapData(patch));
}

user.sendPacket(new WrapperPlayServerBundle());
```

### The media pool

```java
ThreadFactory threads = Thread.ofPlatform()
        .name("VisionDisplay-media-", 1)
        .daemon(true)
        .priority(Thread.NORM_PRIORITY - 1)
        .factory();
ExecutorService media = new ThreadPoolExecutor(
        count, count, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(MEDIA_QUEUE), threads, new ThreadPoolExecutor.AbortPolicy());
```

Never: the queue of the first one has no bound, and the second one decodes on the thread that submits when its
queue is full.

```java
ExecutorService media = Executors.newFixedThreadPool(count);
ExecutorService other = new ThreadPoolExecutor(
        count, count, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(MEDIA_QUEUE), threads, new ThreadPoolExecutor.CallerRunsPolicy());
```

## Measured

### When a benchmark is required

- P14 says when: one per kernel from its first commit, and numbers before and after for every optimisation, in the
  commit of the change.
- The form of a benchmark and of an allocation test, and the command that runs one class, are in "Benchmarks" of
  [tests.md](tests.md); the Gradle wiring is in "The benchmarks" of [build.md](build.md).

| Kernel | Module | Benchmark | Lot |
|---|---|---|---|
| compare a frame to the canvas, copy and mark | `core` | `TileDiffBenchmark` | 3 |
| apply, compare and build patches in tile order and in map order | `core` | `CanvasLayoutBenchmark` | 3 |
| merge a dirty set into rectangles | `core` | `TileMergeBenchmark` | 3 |
| build the patches of a frame | `core` | `PatchBuildBenchmark` | 3 |
| quantise a frame to the Oklab palette table | `media` | `QuantizeBenchmark` | 4 |
| dither a frame to the palette, per dither mode | `media` | `DitherBenchmark` | 4 |
| scale an image, per fit mode | `media` | `ScaleBenchmark` | 4 |
| check the indices of a submitted frame against the palette | `core` | `IndexCheckBenchmark` | 7 |
| apply the mask and the tiles of a delta frame | `core` | `DeltaApplyBenchmark` | 9 |
| read and inflate a `.vf` block | `core` | `VfReadBenchmark` | 9 |

### The table of the benchmarks

One line per benchmark and per set of parameters. A change adds two lines, before and after, with their commits.
The score is the one JMH prints, with its error and its unit; the bytes per call are `gc.alloc.rate.norm`. A line
of a kernel that shows more than 0 bytes per call is a defect. The threshold of P14 reads on this table: a new
score is a regression when it is worse than the old one by more than 5 % of the old one plus the two errors.

Every benchmark class declares the full baseline profile (`@Fork(3)`, `@Warmup(5, 1s)`, `@Measurement(10, 1s)`). The
local numbers below were measured on JDK `25.0.5.1` (Red Hat OpenJDK 25.0.5.1+2) and `Intel Core i5-13420H` with JMH
`1.37` using the quick profile (`-f 1 -wi 2 -w 250ms -i 3 -r 250ms -prof gc` for `6c6cdbd`; `-f 1 -wi 2 -w 500ms -i 3
-r 500ms -prof gc` for the four added benchmarks). Kernel benchmarks show `gc.count ≈ 0` and zero kernel allocations
(verified by the `ThreadMXBean` allocation unit tests; sub-kilobyte `gc.alloc.rate.norm` reflects the constant ~13–27
KB/s JMH profiler background rate). `PatchBuildBenchmark` operates at the frame level (P3) and allocates the exact
`MapPatch` rectangles; `VfReadBenchmark` amortises `ZstdJavaInputStream` block-rewind setup every 60 frames while
allocating 0 bytes per frame inside an open block (`VfFormatTest`).

| Benchmark | Parameters | Score ± error | Bytes per call | Commit | JDK, processor | Date |
|---|---|---|---|---|---|---|
| `CanvasLayoutBenchmark.applyTileOrder` | `maps=12, changed=40%` | `2.835 ± 0.182 us/op` | `0.1 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `CanvasLayoutBenchmark.applyMapOrder` | `maps=12, changed=40%` | `24.030 ± 2.250 us/op` | `0.7 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `CanvasLayoutBenchmark.compareTileOrder` | `maps=12, changed=40%` | `5.414 ± 0.804 us/op` | `0.2 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `CanvasLayoutBenchmark.compareMapOrder` | `maps=12, changed=40%` | `46.902 ± 1.610 us/op` | `1.3 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `CanvasLayoutBenchmark.buildPatchesTileOrder` | `maps=12, changed=40%` | `59.126 ± 4.610 us/op` | `1.7 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `CanvasLayoutBenchmark.buildPatchesMapOrder` | `maps=12, changed=40%` | `7.207 ± 0.826 us/op` | `0.2 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `TileDiffBenchmark.diff` | `maps=12, changed=5%` | `6.090 ± 1.353 us/op` | `0.2 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `TileDiffBenchmark.diff` | `maps=12, changed=40%` | `5.035 ± 0.654 us/op` | `0.1 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `TileDiffBenchmark.diff` | `maps=144, changed=40%` | `111.652 ± 43.235 us/op` | `3.1 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `TileMergeBenchmark.merge` | `maps=12, changed=40%` | `0.461 ± 0.152 us/op` | `0.0 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `TileMergeBenchmark.merge` | `maps=144, changed=40%` | `5.513 ± 0.424 us/op` | `0.2 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `PatchBuildBenchmark.buildPatches` | `maps=12, changed=5%` | `3.162 ± 2.781 us/op` | `10528.1 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `PatchBuildBenchmark.buildPatches` | `maps=12, changed=40%` | `70.931 ± 23.819 us/op` | `189402.0 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `PatchBuildBenchmark.buildPatches` | `maps=144, changed=40%` | `906.141 ± 454.852 us/op` | `2356329.4 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `QuantizeBenchmark.quantize` | `content=photograph, maps=12` | `242.774 ± 39.348 us/op` | `6.8 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `QuantizeBenchmark.quantize` | `content=photograph, maps=144` | `2720.954 ± 556.609 us/op` | `75.6 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DitherBenchmark.dither` | `maps=12, mode=NONE` | `229.632 ± 32.491 us/op` | `6.4 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DitherBenchmark.dither` | `maps=12, mode=BAYER` | `522.313 ± 51.283 us/op` | `14.5 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DitherBenchmark.dither` | `maps=12, mode=BLUE_NOISE` | `543.601 ± 277.499 us/op` | `15.2 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DitherBenchmark.dither` | `maps=12, mode=FLOYD_STEINBERG` | `2257.082 ± 1194.947 us/op` | `62.7 B/op` | `6c6cdbd` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `ScaleBenchmark.scale` | `maps=12, fitMode=FIT` | `5372.143 ± 4478.336 us/op` | `74.5 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `ScaleBenchmark.scale` | `maps=12, fitMode=FILL` | `5536.006 ± 573.174 us/op` | `77.1 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `ScaleBenchmark.scale` | `maps=12, fitMode=STRETCH` | `6016.178 ± 964.830 us/op` | `83.5 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `IndexCheckBenchmark.validate` | `maps=1` | `2.176 ± 0.335 us/op` | `0.0 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `IndexCheckBenchmark.validate` | `maps=12` | `25.834 ± 16.149 us/op` | `0.4 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `IndexCheckBenchmark.validate` | `maps=144` | `310.369 ± 239.573 us/op` | `4.4 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DeltaApplyBenchmark.applyDelta` | `maps=12, changed=5%` | `0.182 ± 0.117 us/op` | `0.0 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DeltaApplyBenchmark.applyDelta` | `maps=12, changed=40%` | `2.361 ± 0.909 us/op` | `0.0 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `DeltaApplyBenchmark.applyDelta` | `maps=144, changed=40%` | `47.590 ± 7.373 us/op` | `0.7 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `VfReadBenchmark.readFrame` | `maps=1, changed=40%` | `4.373 ± 1.515 us/op` | `20365.2 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `VfReadBenchmark.readFrame` | `maps=12, changed=5%` | `10.005 ± 7.626 us/op` | `52838.8 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |
| `VfReadBenchmark.readFrame` | `maps=12, changed=40%` | `36.610 ± 8.874 us/op` | `52807.5 B/op` | `HEAD` | JDK 25.0.5.1, i5-13420H | 2026-12-08 |

### The in-game measure

JMH does not see the network. Every map packet above the compression threshold of the server is compressed per
connection on a Netty thread: that cost shows in game only, and the byte budgets of P5 bound it.

The owner runs the measure at lot 11, on a server with the default settings:

- screens: 4 × 3 maps and 16 × 9 maps;
- contents: a still image, a slideshow, a film;
- viewers: 1, 10 and 50.

Each run records the bytes per viewer and second before and after compression, the CPU of the broadcast threads and
of the Netty threads, the time of a turn of a group (median and 99th percentile), the allocation rate, and the tick
time with and without the screen. The results set the constants marked lot 11 in "Constants to tune" and the default
of `engine.bandwidth-per-viewer`.

Empty until lot 11.

| Screen | Content | Viewers | Bytes per viewer and second, before and after compression | CPU, broadcast and Netty | Turn, median and p99 | Tick time, without and with | Server, JDK, date |
|---|---|---|---|---|---|---|---|

## What holds these rules

A rule held by review is checked by the task reviewer ([workflow.md](workflow.md)). An in-game check is done by the
owner and is never reported as verified ([tests.md](tests.md), "In-game checks").

| Rule | Held by |
|---|---|
| P1 | the architecture test of each module, which refuses `CompletableFuture.join()`, `Future.get()` without a timeout and `Thread.sleep` outside `cli` and the tests; review for what runs on a server thread; the in-game check of the tick time |
| P2 | review; unit tests of the tracking with `FakeTaskScheduler` |
| P3, kernel level | the allocation test of each kernel; `CoreArchitectureTest` and `MediaArchitectureTest`, which refuse `java.util.stream`, `java.util.function`, `java.util.Optional`, a collection, `String.format` and a logger in the kernel packages (`core.tile`, `core.canvas`, `media.quantize`, `media.dither`, `media.scale`) |
| P3, frame and send levels | review; the allocation rate of the in-game measure |
| P4 | the architecture test of each module, which refuses `Executors.newFixedThreadPool`, `newCachedThreadPool`, `newSingleThreadExecutor`, `newScheduledThreadPool` and `ThreadPoolExecutor.CallerRunsPolicy`; unit tests: a pushed source keeps the latest frame only, a full queue fails the load; review for a cache |
| P5 | unit tests of `ByteBudget` with `ManualTicker` and of the group with `FakeTransport`: a viewer that is not writable receives nothing, a short budget sends some rectangles and keeps the others dirty; the in-game check of a throttled client |
| P6 | `neverRunsAGroupOnTwoThreadsAtOnce`, with a test executor that keeps the tasks and runs them in a chosen order; review for a lock held during a send |
| P7 | `LayoutRules.NO_SYNCHRONIZED_METHOD`; review for a `synchronized` block, for CPU work on a virtual thread and for a stage without its executor |
| P8 | a unit test: after the engine is closed, no thread named `VisionDisplay-*` is alive; the architecture test of each module, which refuses `ExecutorService.close()`, `HttpClient.close()` and `Thread.startVirtualThread` outside `cli` and the tests; review for a wait without a duration |
| P9 | unit tests: two viewers of one resolved source cause one load, two screens with one source cause one download; review for the function given to `computeIfAbsent` |
| P10 | the unit tests of the hostile inputs ([security.md](security.md), [tests.md](tests.md)) |
| P11 | unit tests: a group without a viewer asks its provider for nothing, a player in a world without a screen has no task; the rule "no listener of `PlayerMoveEvent`" of [architecture.md](architecture.md) |
| P12 | unit tests of the merge: rectangles cover every dirty tile, never cross a map, cover a clean tile only in a map over `MAX_RECTANGLES_PER_MAP`; `neverPutsMoreThanTheBundleLimitInOneBundle`; the in-game check of a 16 × 9 screen that shows noise |
| P13 | `LayoutRules.BANNED_JDK_TYPES` for `Date` and `Calendar`; unit tests with `ManualTicker`: a late group sends once; review for `System.currentTimeMillis()` |
| P14 | review: a commit that adds or changes a kernel holds its benchmark, its allocation test and its lines in "Measured" |
| P15 | a unit test: a frame that is not decoded keeps the canvas and counts an underrun; review for a read or an inflate on a broadcast thread |
| P16 | a unit test: a frame equal to the canvas sends nothing; `TileDiffBenchmark` |
| P17 | unit tests: playing a stored animation gives the frames of the GIF, an animation over its limit is refused |
| P18 | a unit test of the pool: a full queue rejects, the threads are daemon; the heap bound of the tests ([build.md](build.md)) |
| P19 | the architecture test of `core`, which refuses `FileChannel.map` and `Files.readAllBytes` in the package `format`; a unit test under the heap bound of the tests |
| P20 | `leavesNothingBehindWhenAPlayerQuits`, in the tests of the engine |
| P21 | `dropsAFrameLoadedForASourceThatWasReplaced` |
| "Constants to tune" | review: a bound of the load without a line in that table or in "Limits" of [security.md](security.md) |

## To confirm

The local performance assumptions of lots 1 through 10 (PacketEvents `2.14.0` silent write / flush / bundle APIs,
`ThreadMXBean.getCurrentThreadAllocatedBytes` stability on Java 21 and Java 25, `CompletableFuture.orTimeout`
completion dispatch off the JDK delayer thread, `zstd-java` `0.1.16` streaming decompression on Java 21 and Java 25,
`FileChannel.map` prohibition in `core.format`, FFmpeg pipe draining in `cli`, and map packet header overhead) are
verified on this build. The following in-game checks remain for the owner:

- Whether one encoded buffer suits every viewer of a group with ViaVersion or ProtocolSupport, and whether a handler
  changes a buffer in place (when optimising `prepare`, [architecture.md](architecture.md)).
- Whether the client shows more than 20 updates of a map per second (decides whether the ceiling of `engine.max-fps`
  may pass 20).
- In-game measure of server compression threshold, Netty water marks, broadcast/Netty CPU and server tick time across
  4 × 3 and 16 × 9 screens with 1, 10 and 50 viewers ("The in-game measure" above).
