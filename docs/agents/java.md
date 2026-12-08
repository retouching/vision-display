# Java

The rules of the code, with their reasons. They apply in every module, the tests included. The modules, the packages
and the wiring are in [architecture.md](architecture.md); the Gradle settings of the compiler and of the checks are in
[build.md](build.md). The table at the end of this page names what holds each rule.

## The language level

- The language level is Java 21. The compiler is JDK 25 with `--release 21` ([build.md](build.md)): it refuses every
  language feature and every JDK API newer than 21. The bytecode runs on every JVM from 21 on, including Java 25,
  which Minecraft 26.x requires. The tests run on Java 21 and on Java 25 ([tests.md](tests.md)).
- No preview feature, no incubator module (`jdk.incubator.vector` included), no `--add-opens`, no `--add-exports`:
  a plugin cannot set the flags of the server's JVM.
- Use what Java 21 gives: records, sealed types, pattern matching for `switch` and `instanceof`, record patterns,
  `switch` expressions, text blocks, sequenced collections, virtual threads.
- Not available at this level, so never written: unnamed variables and patterns `_` (Java 22), the foreign function
  and memory API (22), Markdown documentation comments `///` (23), stream gatherers (24), flexible constructor
  bodies (25), scoped values (25), module import declarations (25), structured concurrency (still a preview) and
  string templates (withdrawn).
- A pattern binding that is not read is named `ignored`, since `_` does not exist:
  `case CustomSource ignored -> "custom";`.
- A documentation comment is a classic Javadoc, `/** ... */`, never a Markdown comment `///`.

## Types

- **A value is a `record`.** Its compact constructor validates and copies: `List.copyOf`, `Map.copyOf`,
  `Objects.requireNonNull`.
- **In `api`, a type that may gain a setting or a measure is a `final` class**, with a builder or with accessors
  (`RenderOptions`, `ScreenSpec`, `ScreenStats`): a record cannot gain a component without breaking the code that
  builds it. This is the exception to "a value is a record". A record stays right in `api` for a value that is
  complete by nature (`ScreenGeometry`). The detail is in [api.md](api.md).
- **No array in a record, in any module.** A record compares an array by identity and hands it out to mutation. A
  type that carries an array (`MapPatch`, an indexed frame) is a `final` class with accessors without `get`, no
  `equals` and no `hashCode`; its Javadoc says who writes into the array and until when. A test compares such a type
  field by field (`assertThat(patch.indices()).containsExactly(...)`).
- **A closed set of variants is a `sealed interface`**, read with an exhaustive `switch` and no `default` branch, so
  that a new variant fails the compilation wherever it is not handled.
- **A closed set of constants is an `enum`**; its behaviour is written as methods of the enum.
- **Classes are `final`.** A class is open only when it is designed for extension, and its Javadoc says how.
  Composition comes before inheritance.
- **An interface exists for one of four reasons**: a boundary between modules, a contract of `api`, two
  implementations in production, or a boundary with what a unit test cannot run (time, the server threads, the
  network). A fake alone does not justify an interface: when a test can build the real class, the code uses the
  class. It is L12 ([AGENTS.md](../../AGENTS.md)); the interfaces that cross a module boundary are listed in
  "Interfaces" of [architecture.md](architecture.md).
- **No boolean parameter in a public method**: an enum says what the call means (`FitMode.FILL`, not `true`). One
  exception: the setter of a boolean property, whose one parameter is the boolean (`playback.setLooping(true)`).
- **A builder for three optional settings or more.** A static factory is named `of`, `from`, `create` or `parse`; on
  a sealed type it is named after the variant it builds (`ContentSource.image(file, options)`).
- **`var` is written when the type reads on the same line**: a constructor call, or a factory named after its type
  (`var tiles = new TileSet(layout)`, `var timeout = Duration.ofSeconds(2)`). Never for a number: the type of a
  size, of an offset or of a count (`int` or `long`) is always spelled, because the exact arithmetic of a size
  depends on it.
- **No raw type.** An unchecked cast needs `@SuppressWarnings("unchecked")` on the narrowest element, with the one
  allowed `//` comment that says why it is safe. No other `@SuppressWarnings` is written without the owner.

A record of `core`, with its Javadoc and its checks:

```java
/**
 * A rectangle of tiles of one map.
 *
 * @param map the index of the map in its screen
 * @param column the column of the first tile
 * @param row the row of the first tile
 * @param width the width, in tiles
 * @param height the height, in tiles
 */
public record TileRectangle(int map, int column, int row, int width, int height) {
    /** Refuses an empty rectangle. */
    public TileRectangle {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("rectangle empty: " + width + " x " + height);
        }
    }
}
```

A sealed type and its `switch`. Write:

```java
/**
 * What a screen shows.
 *
 * @since 0.1.0
 */
public sealed interface ContentSource permits ImageSource, UrlSource, VideoSource, CustomSource {
    /**
     * Returns the source of a still image.
     *
     * @param file the image file
     * @param options how the image is fitted and dithered
     * @return the source
     * @since 0.1.0
     */
    static ImageSource image(Path file, RenderOptions options) {
        return new ImageSource(file, options);
    }
}
```

```java
String describe(ContentSource source) {
    return switch (source) {
        case ImageSource image -> "image " + image.file().getFileName();
        case UrlSource url -> "url " + url.template().host();
        case VideoSource video -> "video " + video.file().getFileName();
        case CustomSource ignored -> "custom";
    };
}
```

Never:

```java
String describe(ContentSource source) {
    return switch (source) {
        case ImageSource image -> "image " + image.file().getFileName();
        default -> "other";
    };
}
```

The `default` branch hides the variant that the next release adds: the compiler no longer reports the `switch`.

A type that carries an array. Write:

```java
/**
 * A frame of content: one byte per pixel, each byte an index of the palette.
 *
 * <p>The frame provider that builds the frame writes the array, then hands the frame over. From that moment nothing
 * writes into it.
 */
public final class IndexedFrame {
    private final int width;
    private final int height;
    private final byte[] indices;

    /**
     * Wraps an array without copying it.
     *
     * @param width the width, in pixels
     * @param height the height, in pixels
     * @param indices the indices, row by row; the caller gives the array away
     */
    public IndexedFrame(int width, int height, byte[] indices) {
        if (indices.length != Math.multiplyExact(width, height)) {
            throw new IllegalArgumentException("frame mismatched: " + indices.length + " indices");
        }

        this.width = width;
        this.height = height;
        this.indices = indices;
    }

    /** Returns the width, in pixels. */
    public int width() {
        return width;
    }

    /** Returns the height, in pixels. */
    public int height() {
        return height;
    }

    /** Returns the indices, row by row. The caller reads the array and never writes into it. */
    public byte[] indices() {
        return indices;
    }
}
```

Never:

```java
public record IndexedFrame(int width, int height, byte[] indices) {}
```

An interface with its reason. `Ticker` stands between the code and what a unit test cannot run, the time of the
machine. It is a functional interface of `core` (package `schedule`): production passes `System::nanoTime`, a test
passes `ManualTicker` ([tests.md](tests.md)).

```java
/** A monotonic time source. Production passes {@code System::nanoTime}; tests pass a {@code ManualTicker}. */
@FunctionalInterface
public interface Ticker {
    /**
     * Returns the time elapsed since an arbitrary origin.
     *
     * @return the elapsed time, in nanoseconds
     */
    long nanos();
}
```

- Justified: `Ticker` (time), `Transport` (a boundary between modules: implemented by `backends/bukkit`, faked in
  the tests of `core`).
- Not justified: `TileMerger` beside one `DefaultTileMerger`; `ScreenRegistry` extracted from its one class "for
  testability". The test builds the real class.

## Nullness

- Every package has a `package-info.java` with `@NullMarked` (JSpecify): everything is non-null unless it says
  otherwise.
- `@Nullable` marks the few values that may be absent: a field set after the construction, a lookup miss inside a
  package.
- A public method returns `Optional<T>` for an absent value and an empty collection for no element, never `null`. A
  method that is not public may return `@Nullable`: inside a package the annotation costs no allocation, and
  NullAway makes every caller check it.
- `Optional` is a return type only: never a field, a parameter or a collection element.
- A public method of `api` checks its arguments with `Objects.requireNonNull(value, "name")`.
- When a Bukkit or PacketEvents method returns a value whose nullness is unknown, check it once at the boundary
  (`Objects.requireNonNull` or an explicit branch) and pass a non-null value on. When that is not possible, the
  agent stops and asks the owner.

What NullAway checks, for the author of a class (its Gradle options are in [build.md](build.md)):

- NullAway runs at error level, in JSpecify mode, on every class under `party.maigo.visiondisplay`, whether its
  package is marked or not. `@NullMarked` is written for the reader and for the tools of the plugins that call
  `api`; an architecture test checks that no package lacks it.
- `@Nullable` is the type annotation of JSpecify, and its place follows the type it qualifies: `byte @Nullable []`
  for an array that may be absent, `Map.@Nullable Entry<K, V>` for a nested type, `List<@Nullable String>` for an
  element.
- When NullAway cannot follow a fact that the code guarantees, state the fact:
  `Objects.requireNonNull(value, "why it is set here")`. `@SuppressWarnings("NullAway")` is never written, and a
  nullness error is never silenced with a cast: fix the type.
- NullAway also refuses `Optional.get()` on a value whose presence was not checked.

Write, in the `package-info.java` and in a class of the package:

```java
/** The content groups of a screen. */
@ApiStatus.Internal
@NullMarked
package party.maigo.visiondisplay.core.group;
```

```java
/** The content groups of one screen, by resolved source. Thread-safe: the groups live in a concurrent map. */
public final class GroupRegistry {
    private final Map<ResolvedSource, ContentGroup> groups = new ConcurrentHashMap<>();

    /**
     * Returns the group that shows a resolved source.
     *
     * @param source the resolved source
     * @return the group, or empty when no viewer shares that source
     */
    public Optional<ContentGroup> find(ResolvedSource source) {
        return Optional.ofNullable(lookup(source));
    }

    /**
     * Returns the groups, as a snapshot.
     *
     * @return the groups at the moment of the call
     */
    public List<ContentGroup> groups() {
        return List.copyOf(groups.values());
    }

    @Nullable ContentGroup lookup(ResolvedSource source) {
        return groups.get(source);
    }
}
```

Never:

```java
public ContentGroup find(ResolvedSource source) {
    return groups.get(source);
}

public List<ContentGroup> groups(Optional<UUID> viewer) {
    return viewer.isPresent() ? groupsOf(viewer.get()) : null;
}
```

The first method returns `null` from a public method without saying so. The second takes an `Optional` as a
parameter and returns `null` where an empty list is expected.

## State

- A field is `private`. It is `final` unless it is the mutable state of its owner class. A mutable field is
  `volatile`, guarded by a lock or confined to one thread.
- The owner class states its guard: `@GuardedBy("lock")` (Error Prone) on a field that a lock guards, or one
  sentence of its Javadoc for thread confinement ("Confined to the broadcast thread of its group").
- **No `synchronized`, method or block, anywhere.** A lock is a `ReentrantLock` declared `private final`, named in
  `@GuardedBy`, taken with `lock()` and released in `finally`. A virtual thread that blocks inside `synchronized`
  pins its carrier thread on a Java 21 server, and a rule that depended on the JVM or on a judgement of the author
  would not be applied the same way twice.
- A collection handed out is a snapshot: `List.copyOf`, `Set.copyOf`, `Map.copyOf` at the moment of the call. An
  unmodifiable view over a private collection (`Collections.unmodifiableMap`) never leaves its owner class: the
  caller would read it while the owner class writes. A method never returns its internal mutable collection.
- **No static mutable state, without exception.** `VisionDisplay.service()` holds nothing: it reads the Bukkit
  `ServicesManager`, where the plugin class registers the `ScreenService` at enable
  ([architecture.md](architecture.md)). The one static field that refers to a mutable object is the `HandlerList`
  of an event (see "What the platform imposes").
- No `equals` or `hashCode` on a mutable class. Records provide them for values.
- A type that carries a URL, a URL template or a token overrides `toString()` and prints the redacted form only:
  the scheme, the host, the port and the path, S11 ([security.md](security.md)). The generated `toString()` of a
  record prints every component, the query string included.

Write:

```java
/** The viewers of one content group. */
final class ViewerSet {
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock")
    private final Set<UUID> viewers = new HashSet<>();

    boolean add(UUID viewer) {
        lock.lock();
        try {
            return viewers.add(viewer);
        } finally {
            lock.unlock();
        }
    }

    List<UUID> snapshot() {
        lock.lock();
        try {
            return List.copyOf(viewers);
        } finally {
            lock.unlock();
        }
    }
}
```

Never:

```java
public class ViewerSet {
    public static Set<UUID> viewers = new HashSet<>();

    public synchronized Set<UUID> getViewers() {
        return viewers;
    }
}
```

The class is open, the set is static, public and mutable, the method is `synchronized`, and it hands out the
collection it owns under a `get` name.

## Errors

- A failure of the domain (an unreadable image, an invalid `.vf`, a refused URL) is an unchecked exception that
  derives from `VisionDisplayException`, named after what failed (`InvalidVfException`, `SourceLoadException`).
- A misuse of a method is `IllegalArgumentException`, `IllegalStateException` or `NullPointerException`.
- An exception class declares no `serialVersionUID` and holds only its message, its cause and immutable values.
- No checked exception crosses a module boundary. An `IOException` is caught where the I/O happens and wrapped with
  its cause.
- Nothing is swallowed: an empty `catch` does not exist. A `catch` either turns the failure into another exception
  or into a result that the caller reads, or it is one of the places of "Where an exception ends".
- An `InterruptedException` restores the flag (`Thread.currentThread().interrupt()`) and stops the work. It is a
  request to stop, never a failure to report.
- No exception as control flow, and none thrown inside a hot path, P3 ([performance.md](performance.md)). One
  `catch` of the project decides: the `ClassNotFoundException` of the bootstrap, which detects the platform ("The
  wiring" of [architecture.md](architecture.md)).
- A message reads `<subject> <outcome>: <cause>`, in English, without a secret and without the query string of a
  URL, S11 ([security.md](security.md)). `<cause>` is a few words written in the code, never the `getMessage()` of
  another exception: the message of an exception thrown by other code may quote its whole input.

Write:

```java
long size(Path file) {
    try {
        return Files.size(file);
    } catch (IOException failure) {
        throw new SourceLoadException("media file unreadable: " + file.getFileName(), failure);
    }
}

boolean awaitSlot(Semaphore slots, Duration timeout) {
    try {
        return slots.tryAcquire(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        return false;
    }
}
```

Never:

```java
public long size(Path file) throws IOException {
    return Files.size(file);
}

long sizeOrMinusOne(Path file) {
    try {
        return Files.size(file);
    } catch (Exception failure) {
        return -1;
    }
}
```

The first method lets a checked exception out of its module. The second catches `Exception`, drops the failure and
returns a number that the caller cannot tell from a size.

## Where an exception ends

Every piece of code that runs on its own has one place where its failures end. A failure is logged there, turned
into what its audience sees, and the rest keeps running. The threads are those of "The threads" in
[architecture.md](architecture.md).

| Code that runs | Thread | Its failures end in | The audience sees | What keeps running |
|---|---|---|---|---|
| one pass of the clock thread | clock thread | the `catch` around the pass | a log | the clock thread; the next pass runs |
| the turn of a content group | broadcast pool | the `catch` around the turn | a log; `ScreenSourceErrorEvent` | the broadcast thread and every other group; the source of the failing group ends ([performance.md](performance.md)) |
| a load: a download, a file read, a decoding | virtual thread, media pool, video pool | the last stage of its future | the future of the API fails with a `VisionDisplayException`; `ScreenSourceErrorEvent`; a log | the screen keeps its last valid frame |
| a call into a decoder (ImageIO, zstd) fed with outside bytes | media pool, video pool | the `catch` around that call, which wraps into `SourceLoadException` or `InvalidVfException` | as a load | as a load |
| a task handed to the `TaskScheduler`, repeating or not | server thread | the wrapper inside the `TaskScheduler` implementation | a log | the repeating task; no exception reaches the scheduler of the server |
| a periodic task of an executor | the thread of that executor | the `catch` around its body | a log | the next run |
| the packet listener | network thread | its own body, written so that it cannot throw ([platforms.md](platforms.md)); a call that may throw is wrapped in a `catch` there | nothing on the normal path; a log for a caught failure | the connection of the player; nothing reaches the pipeline of the server |
| a command | server thread | the command dispatcher of the plugin ([platforms.md](platforms.md)) | the sender reads a text of `messages.yml`; a failure that is not a `VisionDisplayException` is also logged | the server; no exception reaches Bukkit |
| the start of the plugin, in `onEnable` | server thread | the `catch` of the plugin class | a log; the plugin disables itself | the server |
| a step of the stop, in `onDisable` | server thread | the `try` around each step | a log | the steps of the stop that follow |
| code of another plugin: a `FrameProducer`, the handlers of an event | virtual thread, events thread, or the thread of the caller | the `catch (Exception failure)` at the call site ([api.md](api.md)) | a log; `ScreenSourceErrorEvent` for a producer | the engine |

- These places, and no other, may catch `RuntimeException`. The call into the code of another plugin is the one
  kind of place that catches `Exception`: that code may throw anything, a checked exception included.
- `Throwable` and `Error` are never caught, `OutOfMemoryError` included. The thread dies, its pool replaces it, and
  the uncaught-exception handler that the thread factory of every executor sets logs the error with the name of the
  thread. The limits of [security.md](security.md) bound the memory so that this does not happen.
- A failure that repeats follows the rule of "Logging": its stack trace once, then a count.
- Work that nobody waits for goes through `execute`, never `submit`: `submit` stores the failure in a `Future` that
  nobody reads.
- A `CompletableFuture` started by the engine ends with a `whenComplete` or a `handle` that routes its failure,
  unless it is returned to a caller whose Javadoc says that the caller handles it.
- A periodic task never lets an exception out: `scheduleAtFixedRate` cancels the task at the first one, without a
  log.

Write:

```java
private void sampleOnce() {
    try {
        samplePositions();
    } catch (RuntimeException failure) {
        failures.report("position sampling", failure);
    }
}
```

`failures` is the object that applies the rule of "Logging" to a failure that repeats; the spec of lot 3 names its
class.

Never:

```java
executor.scheduleAtFixedRate(this::samplePositions, 0, PERIOD_MILLIS, TimeUnit.MILLISECONDS);
executor.submit(this::reload);
```

The periodic task stops at its first exception, without a line in the log; the failure of the submitted task stays
in a `Future` that nobody reads.

## Allowed and forbidden APIs

| Use | Never |
|---|---|
| `java.time` (`Duration`, `Instant`); the injected `Ticker` for elapsed time; an injected `InstantSource` for the date | `Date`, `Calendar`, `Instant.now()`, `System.currentTimeMillis()`, `System.nanoTime()` outside the bootstrap, `Thread.sleep` |
| `java.nio.file` (`Path`, `Files`, `FileChannel`) | `java.io.File`, apart from the one call of "What the platform imposes"; `FileChannel.map`, P19 ([performance.md](performance.md)) |
| `ByteBuffer` with `order(ByteOrder.LITTLE_ENDIAN)` set explicitly | `DataInputStream` for the `.vf` format, the platform byte order |
| `Math.multiplyExact`, `Math.addExact`, `Math.toIntExact` on sizes read from outside | unchecked arithmetic before an allocation |
| `Byte.toUnsignedInt`, `& 0xFF` on palette indices | a signed `byte` compared to a number |
| try-with-resources on every resource whose life is one method: a stream, a channel, a reader, an `ImageInputStream` | a `finally` that closes by hand, a finalizer |
| `shutdownNow()`, then a bounded `awaitTermination`, to stop an executor or the `HttpClient` | `close()` or try-with-resources on an executor or on the `HttpClient` |
| a duration on every wait: `get(timeout, unit)`, `tryAcquire(timeout, unit)`, `orTimeout` | `join()`, `get()` without a timeout, P1 and P8 ([performance.md](performance.md)) |
| `java.util.concurrent` (`ConcurrentHashMap`, `ReentrantLock`, atomics, `CompletableFuture`) | `synchronized`, `wait`/`notify`, `Collections.synchronized*`, `Vector`, `Hashtable`, `StringBuffer` |
| an explicit executor on every asynchronous stage: `supplyAsync(task, executor)`, `thenApplyAsync(step, executor)` | `parallelStream()`, an asynchronous method of `CompletableFuture` without its executor (the common pool) |
| the one named executor of virtual threads ("The threads" of [architecture.md](architecture.md)) | `Thread.startVirtualThread`, `Thread.ofVirtual().start` outside the factory of that executor |
| `System.Logger`, received through the constructor | `System.out`, `printStackTrace()`, a static logger, `System.getLogger` |
| `RandomGenerator`, with a fixed seed in tests | a `Random` shared between threads |
| a constructor parameter | `ThreadLocal`, a singleton, a static setter |

- Elapsed time (a deadline, a period, a backoff) is read from the injected `Ticker`, `long nanos()`. The date, when
  a behaviour needs it (an HTTP date, a file timestamp), comes from an injected `java.time.InstantSource`.
- The function given to `computeIfAbsent` only builds a small object: it never loads, decodes nor waits, because
  the map holds a lock while it runs, P9 ([performance.md](performance.md)).
- Also never: reflection and `setAccessible`, `sun.*` and `Unsafe`, Java serialization, `clone()`, `System.exit`
  outside `cli`, a wildcard import.
- Two calls of the project look a class up by name, both in the bootstrap: `Class.forName`, which detects the
  platform, and `ServiceLoader`, which loads the Paper backend. The provider that `ServiceLoader` builds is `public`
  with a public constructor without parameter ("The wiring" of [architecture.md](architecture.md)).

### Stopping an executor

This section is the home of the model that P8 ([performance.md](performance.md)) and [platforms.md](platforms.md)
refer to. An executor and the `HttpClient` live as long as the plugin. They are never in a try-with-resources and
never closed with `close()`: both wait for the running work without a bound, and `onDisable` runs on a server thread. At
disable each one receives `shutdownNow()`, then a bounded `awaitTermination`, then one `WARNING` that names what is
still running. Every executor shares one deadline, so that the whole stop waits `SHUTDOWN_WAIT` at most, a constant
of "Constants to tune" in [performance.md](performance.md). The order of the stop is in "The life of the plugin" of
[platforms.md](platforms.md).

```java
void stop(ExecutorService executor, String name, long deadlineNanos) {
    executor.shutdownNow();

    try {
        long waitNanos = Math.max(0, deadlineNanos - ticker.nanos());

        if (!executor.awaitTermination(waitNanos, TimeUnit.NANOSECONDS)) {
            logger.log(Level.WARNING, "{0} was still running when the plugin stopped", name);
        }
    } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
    }
}
```

The caller computes the deadline once, `ticker.nanos()` plus `SHUTDOWN_WAIT`, and passes it to every stop. The
`HttpClient` is stopped the same way: `client.shutdownNow()`, then `client.awaitTermination(Duration)` with what
remains of the deadline.

Never:

```java
try (ExecutorService media = Executors.newFixedThreadPool(threads)) {
    media.submit(this::decode);
}
```

`close()` waits for the decoding without a limit, the queue of `newFixedThreadPool` has no bound, the threads have
no name, and the failure of the task is lost.

## Names

- Types are nouns, methods are verbs, in the usual Java case. An acronym is written as a word: `UrlSource`,
  `HttpFetcher`, `VfReader`, never `URLSource`.
- A name says the role, never the pattern: no `Impl` suffix, no `I` prefix, no `Abstract` prefix on a type that
  callers use, and no type name that ends in `Utils`, `Helper`, `Manager` or `Data` (`ScreenRegistry`, never
  `ScreenManager`).
- An implementation is named after what sets it apart: `BukkitTaskScheduler`, `RegionTaskScheduler`.
- Variants of one concept are qualified symmetrically: `PulledFrameProvider` and `PushedFrameProvider`, never
  `FrameProvider` beside `PushedFrameProvider` for two sibling classes.
- Accessors have no `get` prefix: `screen.id()`, `geometry.columns()`. A boolean reads `isLooping()`, `hasViewers()`.
- A method that implements or overrides a method of another library keeps the name of that method
  (`System.Logger.getName()`, `Supplier.get()`). The accessors that the project adds to the same class have no
  `get`.
- A package is one lower-case singular word.
- A test class is `<Subject>Test`; a test method is a sentence in camelCase that states the behaviour:
  `mergesAdjacentTilesIntoOneRectangle`.
- The words of the domain are those of "The words" in [architecture.md](architecture.md): one word per concept, in
  the names as in the Javadoc.

## What the platform imposes

Bukkit forces six deviations from the rules of this page. Each one stays in the class that needs it, and nothing
else deviates.

- **Two names.** An event declares `getHandlers()` and the static `getHandlerList()`. Both keep their `get` prefix.
- **One static field.** The `HandlerList` of an event is `private static final`. It refers to a mutable object:
  Bukkit registers the listeners in it.
- **One boolean parameter.** The constructor of an event takes the `async` flag that the constructor of the Bukkit
  `Event` requires ([api.md](api.md)).
- **Public classes that no other package uses.** The server builds the plugin class by reflection: the class is
  `public`, with a public constructor without parameter. A listener class and its `@EventHandler` methods are
  `public`: the server calls them by reflection.
- **One field written after the construction.** The server builds the plugin class before `onEnable`. The class
  holds one field, the started plugin, `@Nullable`, written by `onEnable` and by `onDisable` on a server thread
  ("The life of the plugin" of [platforms.md](platforms.md)).
- **`java.io.File`, once.** The plugin class turns the data folder into a `Path` at once, with
  `getDataFolder().toPath()`. Every other line of the project receives the `Path`.

## Constants and values

Three questions, asked in this order, say where a value lives:

1. May an administrator change it? Then it is a limit: a setting, read at enable and at `/vd reload` into the
   settings record of the module that consumes it ("The settings" of [platforms.md](platforms.md)). The form of a
   limit is S15 and "Limits" of [security.md](security.md). The code holds its default value as a constant of that
   settings record, and no other class repeats the number.
2. Otherwise, is one of these true: the value may be tuned after a measure (a duration, a capacity, a cadence), it
   is built once (a compiled pattern, a lookup table), two places use it, or it is a size of the domain? Then it is
   a constant.
3. Otherwise it stays inline where it is used, and so does a fixed text of the code: an exception message, a log
   line, a configuration key.

- A constant is `private static final` in the class that owns the concept, UPPER_SNAKE_CASE. It becomes
  package-private or public only when another class reads it.
- The sizes of the domain have one home each: the side of a map (128 pixels), the side of a tile (16 pixels), the
  number of tiles of a map (64), the size of the `.vf` header. No other class writes the literal of one of these
  sizes: it reads the constant (`Tile.SIZE`).
- The side of a tile may still change when the `.vf` format is frozen (lot 9): no test and no layout assumes 16
  other than through that constant.
- A constant to tune is listed in "Constants to tune" of [performance.md](performance.md) with its starting value
  and the measure that settles it.
- No class holds constants alone.
- A text that a player or a command sender reads is never in the code: it lives in `messages.yml` ("Commands and
  messages" of [platforms.md](platforms.md)).

Write:

```java
final class Tile {
    static final int SIZE = 16;
}
```

```java
final class UrlTemplateParser {
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-z]+)}");

    void requireHttp(String scheme) {
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new SourceRefusedException("url refused: scheme is neither http nor https");
        }
    }
}
```

Never:

```java
public final class Constants {
    public static final int SIXTEEN = 16;
    public static final String HTTP = "http";
    public static final String ERROR_SCHEME = "url refused: scheme is neither http nor https";
}
```

The class exists only to hold constants, names a constant after its value, makes the three public without a reader,
and turns a text used once into a constant.

## Javadoc and comments

- Every public and protected type and member has a Javadoc, in every module. In `api` it is complete and checked by
  doclint ([api.md](api.md)); elsewhere the summary sentence is the minimum.
- Outside `api` this rule is held by review: no tool reports a missing comment there.
- Every public type and member of `api` carries `@since`. Before the first release the tag reads `@since 0.1.0`.
- The summary sentence is in the third person and says what the element does or is: "Merges the dirty tiles of a
  viewer into rectangles.", "The side of a tile, in pixels."
- A Javadoc states the contract that the signature cannot: units, ranges, ownership of an array, the thread that
  calls, what happens on failure.
- No `//` comment, except one that gives a reason the code cannot express: a quirk of the protocol, a measured
  choice with its number. Never a comment that repeats the code, a commented-out line, a `TODO` or a `FIXME`: an
  open point goes to the owner as a question. A line of `ROADMAP.md` is written only with the owner's agreement.

Write:

```java
// The client refuses a bundle of more than 4096 packets.
private static final int MAX_BUNDLE_PACKETS = 2048;
```

Never:

```java
// Spawn the item frames
transport.spawnItemFrames(viewer, layout);
// TODO: handle errors
// transport.destroyItemFrames(viewer, layout);
```

The first comment repeats the code, the second leaves a `TODO`, the third keeps a commented-out line.

## Logging

- `core` and `media` log through a `System.Logger` that they receive in their constructor. `cli` writes to the
  standard streams.
- In the plugin, that logger is `PluginSystemLogger`, an adapter in the root package of `vision-display` that
  writes to the logger of the plugin, with the levels of the table below.
- Never call `System.getLogger`: its output does not carry the name of the plugin.
- `INFO` for what an administrator must see once (enabled, a screen restored); `WARNING` for a source that fails
  or a step that fails while the rest goes on; `ERROR` for a failure that ends the plugin or one of its threads (a
  start that fails, an `Error` that kills a thread); `DEBUG` for the rest. Nothing is logged per frame, per packet
  or per viewer.
- A failure that repeats (a URL down at each refresh, a turn that throws at each frame) is logged in full the first
  time, with its stack trace when the code did not expect it, then counted: one line per minute at most, with the
  count, and one line when it stops. Never one line per attempt, per pass or per frame.
- A log never holds a secret, the query string of a URL (S11), or the address of a player. A value from outside
  loses its control characters before it enters a log line (S19). Both rules are in [security.md](security.md).
- A log line is a text of the code: it stays inline, in English. What a player or a command sender reads comes
  from `messages.yml` ([platforms.md](platforms.md)).

| Level of `System.Logger` | Level that `PluginSystemLogger` writes |
|---|---|
| `ERROR` | `SEVERE` |
| `WARNING` | `WARNING` |
| `INFO` | `INFO` |
| `DEBUG`, `TRACE` | `FINE`, which a server hides unless its administrator lowers the level |

## Blank lines

Blank lines inside a method body are written by the author: the formatter is not relied on to add one (see "To
confirm"). Spacing is part of the code and is reviewed like a name.

- A method body is cut into paragraphs, one per step: checking the arguments, reading the state, computing, the side
  effect, the result. One blank line separates two paragraphs.
- A group of guard clauses is one paragraph, followed by a blank line.
- A control block of more than one statement (`if`, `for`, `while`, `switch`, `try`) has a blank line before and
  after it, unless it opens or closes the block that holds it.
- `lock.lock()` stays on the line above its `try`: the two lines are one step.
- A final `return` that follows two statements or more stands after a blank line.
- A variable is declared in the paragraph that uses it. Lines that work on the same value stay together.
- Members are separated by one blank line. Fields that belong together form one group without a blank line; a blank
  line separates the constants, the fields, the constructors and the methods.
- A body of three statements or fewer needs no blank line. No blank line after `{` nor before `}`.
- A method that needs more than four paragraphs is split: each step becomes a private method named after what it
  does. The name replaces the comment that would have introduced the paragraph.

Write:

```java
int sendTo(ViewerState viewer, List<MapPatch> patches, PreparedPatches prepared, long nowNanos) {
    if (patches.isEmpty()) {
        return 0;
    }
    if (!transport.isWritable(viewer.id())) {
        viewer.keepDirty(patches, 0);
        return 0;
    }

    int count = affordable(viewer.budget(), patches, nowNanos);

    if (count < patches.size()) {
        viewer.keepDirty(patches, count);
    }
    if (count == 0) {
        return 0;
    }

    int bytes = transport.send(viewer.id(), prepared, 0, count);
    counters.sent(bytes);

    return bytes;
}
```

Never:

```java
int sendTo(ViewerState viewer, List<MapPatch> patches, PreparedPatches prepared, long nowNanos) {
    if (patches.isEmpty()) {
        return 0;
    }
    if (!transport.isWritable(viewer.id())) {
        viewer.keepDirty(patches, 0);
        return 0;
    }
    int count = affordable(viewer.budget(), patches, nowNanos);
    if (count < patches.size()) {
        viewer.keepDirty(patches, count);
    }
    if (count == 0) {
        return 0;
    }
    int bytes = transport.send(viewer.id(), prepared, 0, count);
    counters.sent(bytes);
    return bytes;
}
```

This example shows the spacing only: the model of a send is "Sending a frame to the viewers of a group" in
[performance.md](performance.md). Every example of these pages follows the rule, and the task reviewer reports a
body that does not ([workflow.md](workflow.md)).

## Formatting

Spotless owns the line breaks, the indentation, the imports and the licence header: palantir-java-format, ordered
imports without wildcards, the Apache 2.0 licence header on every source file, UTF-8, LF, a final newline. Blank
lines inside a body belong to the author (see "Blank lines"). Run `./gradlew spotlessApply` before staging; never
format by hand against it.

## What holds these rules

The master table of the structure, with the name of each architecture rule, is in "The rules and what holds them"
of [architecture.md](architecture.md). This table covers the rules of this page. A rule held by review is checked
by the task reviewer ([workflow.md](workflow.md)). An agent never disables a check and never adds a
`@SuppressWarnings` for one without the owner.

| Rule | Held by |
|---|---|
| the language level; no API newer than 21 | the compiler, `--release 21` |
| no preview feature, no `--add-opens`, no `--add-exports` | the compiler options, set once in the convention plugin ([build.md](build.md)) |
| no raw type, no unchecked cast, no other compiler warning | the compiler, `-Xlint:all -Werror` |
| a value is a record; in `api`, a `final` class for a type that may grow | review |
| no array in a record | Error Prone `ArrayRecordComponent` |
| a missing case of a `switch` over a sealed type or an enum | the compiler |
| no `default` branch on an enum | Error Prone `UnnecessaryDefaultInEnumSwitch` |
| no `default` branch on a sealed type | review |
| classes are `final` | ArchUnit `LayoutRules.CLASSES_ARE_FINAL` |
| an interface has one of the four reasons | review; ArchUnit `LayoutRules.NO_PATTERN_NAME` for `Impl` and `I` |
| no boolean parameter, builders, factory names, `var` | review |
| nullness; no `Optional.get()` without a check | NullAway |
| every package is `@NullMarked` | ArchUnit `LayoutRules.PACKAGES_ARE_MARKED` |
| `Optional` as a return type only; no `null` from a public method that returns a collection | review; Error Prone `ReturnsNullCollection` |
| fields are `private` | ArchUnit `LayoutRules.FIELDS_ARE_PRIVATE` |
| fields are `final` unless they are the state of their owner class | Error Prone `FieldCanBeFinal` and review |
| a field guarded by a lock is read and written under that lock | Error Prone `GuardedBy` |
| thread confinement stated in the Javadoc; a snapshot handed out; no `equals` on a mutable class | review |
| no static mutable state | ArchUnit `LayoutRules.STATIC_FIELDS_ARE_FINAL`, Error Prone `NonFinalStaticField` |
| no `synchronized` method | ArchUnit `LayoutRules.NO_SYNCHRONIZED_METHOD` |
| no `synchronized` block | review |
| a redacted `toString()` on a type that carries a URL | the test `neverPrintsTheQueryStringOfAUrl` ([tests.md](tests.md)) and review |
| nothing is swallowed | Error Prone `EmptyCatch` and review |
| an `InterruptedException` restores the flag | Error Prone `InterruptedExceptionSwallowed` and review |
| a future is returned, chained or handled | Error Prone `FutureReturnValueIgnored` and review |
| where an exception ends; no `catch` of `Exception` elsewhere | review |
| no `java.io.File`, `Date`, `Calendar`, `ThreadLocal`, Java serialization, `Vector`, `Hashtable`, `StringBuffer` | ArchUnit `LayoutRules.BANNED_JDK_TYPES` |
| no reflection, no `sun.*`; `Class.forName` in the bootstrap alone | ArchUnit `LayoutRules.SERVER_INTERNALS` and the architecture test of each module |
| no `System.out`, no `System.exit` outside `cli` | Error Prone `SystemOut` and `SystemExitOutsideMain` |
| no wildcard import | Error Prone `WildcardImport` |
| no `close()` on an executor or on the `HttpClient`; no `Thread.startVirtualThread`; no `join()`, no `get()` without a timeout, no `Thread.sleep` | the architecture test of each module (P1 and P8, [performance.md](performance.md)) |
| an explicit executor on every asynchronous stage; `execute` against `submit` | review |
| one top-level type per file | Error Prone `MultipleTopLevelClasses` |
| no `get` prefix on an accessor | ArchUnit `LayoutRules.NO_GET_PREFIX` |
| no `Impl` suffix, no `I` prefix | ArchUnit `LayoutRules.NO_PATTERN_NAME` |
| the other rules of "Names" | review |
| what the platform imposes stays in its class | review; `LayoutRules.NO_GET_PREFIX` exempts the methods that a supertype or Bukkit imposes |
| constants and values | review |
| Javadoc of `api`, `@since` included | `-Xdoclint:all -Werror` in `:api:javadoc` |
| Javadoc outside `api`; no `//` comment without a reason; no `TODO` | review |
| logging | review; Error Prone `SystemOut` for the standard streams |
| blank lines | review |
| line breaks, indentation, imports, licence header | Spotless: `spotlessCheck` in the pre-commit hook |

## To confirm

These points are not verified. Each one names the lot or the check that settles it; until then no code relies on
it without that check.

- palantir-java-format keeps the blank lines of the author, never adds one inside a method body, and already puts
  the blank line between two members: lot 1, on the version of the catalog.
- Error Prone `UnusedVariable` accepts a pattern binding named `ignored` in a `switch`: first build of lot 1.
- The names and the default severity of the Error Prone checks of the table above (`ArrayRecordComponent`,
  `UnnecessaryDefaultInEnumSwitch`, `FieldCanBeFinal`, `GuardedBy`, `NonFinalStaticField`, `EmptyCatch`,
  `InterruptedExceptionSwallowed`, `FutureReturnValueIgnored`, `ReturnsNullCollection`, `SystemOut`,
  `SystemExitOutsideMain`, `WildcardImport`, `MultipleTopLevelClasses`): lot 1, on the version of the catalog.
- ArchUnit sees the `synchronized` modifier of a method and never a `synchronized` block: lot 1.
- The lints of `-Xlint:all` that JDK 25 reports on this code, and the list of those switched off
  ([build.md](build.md)): first build of lot 1.
- Bukkit requires `getHandlers()` and the static `getHandlerList()` on an event, and Spigot 1.21 gives the data
  folder of a plugin as a `java.io.File` only: the Javadoc of Spigot 1.21, at lot 5.
- Whether the server calls a listener class and its `@EventHandler` methods when they are not `public`: lot 5.
  Until then they are `public`.
- Whether Bukkit unregisters the services of a plugin when it is disabled: lot 5
  ([architecture.md](architecture.md)).
- What PacketEvents does with an exception that a packet listener throws: lot 5. Until then the listener catches
  everything it may throw.
- The message of `URISyntaxException` quotes the whole input: the Javadoc of the JDK, at lot 8.
