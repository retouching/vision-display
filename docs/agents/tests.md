# Tests

How a behaviour is proved: the unit tests, the fakes, the properties, the failure paths, the allocation tests and
the shape of a benchmark. The threshold that refuses a slower change and the table "Measured" are in
[performance.md](performance.md); the Gradle wiring of the test tasks is in [build.md](build.md).

## What a test is here

Every test is a unit test. It runs in the JVM of Gradle, in milliseconds, with no Minecraft server, no client and no
real network.

- No integration test, no end-to-end test, no test server, no MockBukkit, no container: a simulated server proves
  nothing about what a client draws, and it makes the suite slow.
- No mocking library. A collaborator is replaced by a fake written by hand.
- No property-based testing library. A property is a parameterized test over a list of seeds (see "Properties").
- What only a running game can show (a packet the client accepts, a frame that renders) is not tested here: the
  implementer lists it in its report as an in-game check, and never reports it as verified.

## The tools

| Tool | Use |
|---|---|
| JUnit Jupiter, of the current major of JUnit | the tests, the parameterized tests and the properties |
| AssertJ, a stable release | every assertion |
| ArchUnit | the architecture rules of [architecture.md](architecture.md) |
| JMH | the benchmarks, compiled by `check` and never run by it |

- This page names no version: the versions live in `gradle/libs.versions.toml` and nowhere else, and the identity
  of each artifact is in [build.md](build.md).
- AssertJ is a stable release, never a milestone nor a release candidate.
- The tests run on Java 21 and on Java 25, the two JVMs of the servers of the range ([build.md](build.md) holds the
  wiring). A test never depends on the version of the JVM that runs it.
- A new test library is a new dependency: the owner's call.

## Test first

- The unit test of a behaviour is written before its code. The implementer writes the test, runs it, sees it fail
  for the expected reason, then writes the code that makes it pass.
- A commit that adds or changes a behaviour holds its unit tests ("Definition of done" in
  [AGENTS.md](../../AGENTS.md)).
- A task without a behaviour has no unit test: a Gradle file, a workflow, a hook, a document, a measure, the check
  of an assumption. Most tasks of lot 1 are of that kind. Its plan names a proof instead
  ([workflow.md](workflow.md)): the command that must pass with its expected output (`./gradlew check` on the empty
  project), or the evidence to record (the source read, the numbers, the machine, the date).
- A unit test is never written for the form, to give such a task a test.
- What needs a running game belongs to the owner: the task writes how to measure or what to look at, and leaves the
  result as an in-game check.

## The shape of a test

- One test class per subject, `<Subject>Test`, in the package of the subject.
- A test method states one behaviour as a sentence in camelCase: `marksOnlyTheTileAFrameChanges`,
  `refusesAUrlThatResolvesToALoopbackAddress`. No `test` prefix, no `@DisplayName`.
- Three parts, separated by a blank line: what is given, the call, what is asserted. One behaviour per test.
- Cases that differ only by their data are one `@ParameterizedTest`.
- A test asserts a behaviour that a caller can observe, never a private detail nor the number of calls to a
  collaborator.
- Every test asserts a result. A test with no assertion, or whose only check is that no exception is thrown, is a
  finding of the review.
- A type that carries an array is compared field by field (`assertThat(patch.indices()).containsExactly(...)`):
  it has no `equals` ([java.md](java.md)).
- Tests follow the rules of [java.md](java.md), `var` and the blank lines included.

```java
@Test
void marksOnlyTheTileAFrameChanges() {
    byte[] canvas = FrameFixtures.solid(1, WHITE);
    byte[] frame = FrameFixtures.solid(1, WHITE);
    frame[0] = BLACK;

    long changed = TileDiff.changedTiles(canvas, frame, 0);

    assertThat(changed).isEqualTo(1L);
}
```

`FrameFixtures.solid(maps, index)` builds a frame of one palette index, for that number of maps. `changedTiles`
returns one bit per tile of the map, the first tile in bit 0. `WHITE` and `BLACK` are two palette indices,
constants of the test class.

## Fakes and fixtures

- A fake is written by hand. It implements the real internal interface and keeps what it received: `FakeTransport`
  records what each viewer was sent and answers `isWritable` as the test sets it, `FakeTaskScheduler` runs tasks
  when the test says so.
- `ManualTicker` is the fake of `Ticker`. It is named after what sets it apart, like any implementation
  ([java.md](java.md)): a test moves its time by hand.
- A fake lives in the `testFixtures` source set of the module that owns the interface, so that the modules that
  depend on it reuse it.
- A fake exists for an interface that has one of the four reasons of [java.md](java.md). A class that a test can
  build is built: it gets neither a fake nor an interface.
- Frames are built by small fixture methods, `FrameFixtures.solid(maps, index)` or
  `FrameFixtures.noise(maps, random)`, never loaded from a file when a few lines can build them.
- Reference `.vf` files will live in `core/src/test/resources/vf/`, each with the frames it must decode to. They
  arrive at lot 9 with `docs/vf/conformance.md`, whose conformance contract they are: a change of one of them
  changes that page in the same commit.
- Images for `media` are generated in the test when they are simple (a gradient, a checker); a real file is kept
  only when its encoding is what the test is about (an interlaced PNG, a GIF with disposal methods).

Write:

```java
/** A ticker whose time a test moves by hand. */
public final class ManualTicker implements Ticker {
    private final AtomicLong nanos = new AtomicLong();

    @Override
    public long nanos() {
        return nanos.get();
    }

    /**
     * Moves the time forward.
     *
     * @param duration the time that passes
     */
    public void advance(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }
}
```

Never:

```java
Transport transport = mock(Transport.class);

engine.runTurn(group);

verify(transport, times(1)).send(any(), any(), anyInt(), anyInt());
```

This test needs a mocking library and asserts the number of calls to a collaborator. With `FakeTransport`, the
test asserts what the viewer was sent.

## Determinism

- No `Thread.sleep`, no system time: time comes from `ManualTicker`.
- A test uses a direct executor, never a thread pool, whenever the behaviour does not depend on concurrency. A
  concurrency test names, in its method name, the interleaving it checks.
- Random data comes from a `RandomGenerator` built from a fixed seed. In a property the seed is the argument of
  the test, so a failure names it.
- Temporary files use `@TempDir`. The build points `java.io.tmpdir` inside `build/`, never `/tmp`.
- URL tests talk to `com.sun.net.httpserver.HttpServer`, bound to the loopback address on a free port. No test
  reaches the Internet. "Seams for hostile inputs" says how the downloader under test reaches that server.
- No test depends on another, on the order of execution or on the working directory.

## Seams for hostile inputs

The code that receives hostile inputs is tested without the network, without a real process and without a switch
in the production code.

- The downloader receives, through its constructor, its resolver (a function from a host name to its addresses)
  and its address check (a predicate on an address). Both are types of the JDK (`Function`, `Predicate`): no
  interface exists for a test alone, and none is needed. Production passes the resolver of the JDK and the address
  filter of [security.md](security.md).
- A test of the downloader passes a resolver that maps made-up names (`public.test`, `metadata.test`) to the
  addresses it chooses, and a check that lets its loopback server through.
- The address filter is tested on its own, without a server and without DNS: `UrlFilterTest` holds one
  parameterized case per refused range, with its first address, its last address and the two neighbours outside it
  ([security.md](security.md)).
- Production code has no way to skip the address check: no setting, no system property, no environment variable,
  no setter, no "test mode" (S18, [security.md](security.md)). The task reviewer reports one as Critical.
- The FFmpeg launcher of `cli` receives the function that starts a process, from a list of arguments to a
  `Process`. A test passes one that returns a scripted process.
- Deadlines, backoff and refresh intervals read `ManualTicker`. One wait uses real time, the deadline of an HTTP
  exchange: the handler of the test server holds its answer on a `CountDownLatch`, the downloader receives a
  deadline of 200 ms at most, and the test releases the latch in a `finally`. `Thread.sleep` stays forbidden.
- A symbolic link is made with `Files.createSymbolicLink` under `@TempDir`, behind an `assumeTrue` for the systems
  that refuse it.

## What each module tests

| Module | Behaviours |
|---|---|
| `api` | the validation of the value types and of the builders; the redacted `toString()` of every type that carries a URL |
| `core` | geometry of a screen, tiles and their merge, content groups, viewer states, backpressure, the byte budget and the partial send, the schedule of the groups, reading and writing `.vf`, the reference files; a frame equal to the canvas sends nothing |
| `media` | colour conversion, dithering, scaling and fit modes, GIF timing and disposal, the address filter, the cache, conditional requests, URL templates |
| `backends/bukkit` | the version tables, the translation of patches into packet data, the tracking logic with a fake scheduler |
| `backends/paper` | the choice of the scheduler for each kind of task; the provider that `ServiceLoader` loads |
| `vision-display` | parsing of commands and their permissions, reading and writing the configuration files |
| `cli` | parsing of arguments, the FFmpeg argument list |

Serialising a packet is the work of PacketEvents and is not tested here.

## Properties

A property is a `@ParameterizedTest` over a list of seeds. Random data comes from a `RandomGenerator` built from
the seed; the seed is the argument, so the report of a failure names it. A seed that once failed stays in the list.

```java
@ParameterizedTest
@ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
void leavesTheCanvasEqualToTheFrame(long seed) {
    var random = new SplittableRandom(seed);
    byte[] canvas = FrameFixtures.noise(1, random);
    byte[] frame = FrameFixtures.withChangedTiles(canvas, 40, random);

    TileDiff.changedTiles(canvas, frame, 0);

    assertThat(canvas).isEqualTo(frame);
}
```

The properties of the project:

- a canvas to which the deltas are applied always equals the target frame;
- merged rectangles cover every marked tile; they cover a clean tile only in a map over `MAX_RECTANGLES_PER_MAP`
  ([performance.md](performance.md));
- merged rectangles never cross a map, and a map never gives more than `MAX_RECTANGLES_PER_MAP` of them;
- a `.vf` file written then read gives back the same frames;
- no non-public address passes the address filter, whatever its spelling (decimal, octal, IPv4-mapped IPv6);
- whatever the value of a variable, the expanded URL keeps the scheme, the host and the port of its template;
- a reference `.vf` in which one field is overwritten by an arbitrary value, or which is cut at an arbitrary
  length, or in which one arbitrary byte after the magic is changed, either decodes to frames of the declared size
  or fails with `InvalidVfException`: no other exception, no hang;
- the same property for each decoder of `media`, from a valid file of each format it reads: the outcome is a frame,
  a `SourceRefusedException` or a `SourceLoadException`.

## Failure paths

A behaviour that refuses, gives up or cleans up has its test, in the commit that adds it. At least:

| Module | Failure paths |
|---|---|
| `core` | a `.vf` cut at every field boundary; each header field at 0, at its maximum and one over its limit; a block that inflates past its declared size; a zstd window over the limit; a mask with more bits than the block has tiles; a pixel outside the palette; an index entry outside the file; a viewer that never becomes writable; a frame provider that throws; a result that arrives for a replaced source |
| `media` | each refused address range; a host with several addresses, one refused; a redirect to a refused address, a redirect loop, one hop too many; a body one byte over the limit, with and without `Content-Length`; a `Content-Length` that lies; a content-coded answer; a body that stalls; a status other than 200 and 304; unknown magic bytes, and magic bytes that disagree with `Content-Type`; an image over the pixel limit; a GIF with one frame too many; a GIF over the animation budget; a truncated image |
| `backends/bukkit` | an unknown server version; a player who quits during a send; a `Respawn` noted twice |
| `vision-display` | every subcommand without its permission; a subcommand that needs a player, from the console; a path with `..`, an absolute path, a path through a symbolic link that leaves `media/`; an invalid identifier; an invalid value, an unknown key, a missing file and an overflowing number in `config.yml`; a reload that fails and leaves the settings as they were; an unreadable `screens.yml`; a write that fails |
| `cli` | an input named `-version`, `concat:a\|b` and `http://host/x`; a fake process that exits with an error, stalls, or closes its output in the middle of a frame; the partial output that is deleted |

Some failure paths have a fixed test name, so that a review finds them:

| Module | Test |
|---|---|
| `api`, `media` | `neverPrintsTheQueryStringOfAUrl`, parameterized over the `toString()` of every type that carries a URL, the message of every exception of the loader and the `toString()` of every event |
| `core` | `dropsAFrameLoadedForASourceThatWasReplaced`; `neverRunsAGroupOnTwoThreadsAtOnce`, with a test executor that keeps the tasks and runs them in a chosen order; `leavesNothingBehindWhenAPlayerQuits` |
| `media` | `UrlFilterTest`; `refusesAGifWhoseDecodedSizeExceedsTheAnimationBudget`, `refusesAHostThatOnlyEndsWithAnAllowedHost`, `refusesARedirectFromAnAllowedHostToAnotherHost`, `refusesAnAllowedHostThatResolvesToAPrivateAddress`, `refusesATemplateWithAVariableInTheHost`, `encodesADotOnlyValue` |
| `backends/bukkit` | `neverPutsMoreThanTheBundleLimitInOneBundle` |
| `vision-display` | `keepsThePreviousFileWhenTheWriteFails`, `neverOverwritesAFileItCouldNotRead`, `keepsAScreenWhoseWorldIsNotLoaded` |

The test task runs with a bounded heap and a default timeout per test, both set once in [build.md](build.md): an
allocation sized by a hostile input fails with `OutOfMemoryError`, and a parser that loops fails, where both would
otherwise pass unnoticed.

## Architecture tests

Each module has one architecture test, `<Module>ArchitectureTest`. The rules, their names and their model are in
"The rules and what holds them" of [architecture.md](architecture.md), with the three rules of their writing: each
rule ends with `.allowEmptyShould(true)`, `archunit.properties` never sets `archRule.failOnEmptyShould`, and a rule
names its packages through the constants of its test class.

## Running

- During the iterations, run the tests of the behaviour only:
  `./gradlew :<module>:test --tests '<TestClass>'`.
- The architecture tests of a module: `./gradlew :<module>:test --tests '*ArchitectureTest'`.
- The whole build, `./gradlew check`, runs once at the end of the work, under the conditions of "Definition of
  done" in [AGENTS.md](../../AGENTS.md). Never run the whole suite during the iterations.
- A failing test is never left failing, whoever wrote it. The code is corrected when the test states the expected
  behaviour; the test is corrected when the test is wrong, or when the brief changes that behaviour. A test is
  never deleted, disabled (`@Disabled`) or loosened to pass.
- A flaky test is a bug of the test: its source of non-determinism is found and removed. A retry is never added.

## In-game checks

When a change touches what a player sees, the report ends with the list that the owner must check in the game,
each line giving the platform, the version and what to look at:

```
In-game checks (not verified here):
- Folia 26.2: the screen reappears after a teleport to another region.
- Spigot 1.21: two players see two different images on the same screen.
```

- An agent never starts a Minecraft server and never reports one of these lines as verified.
- The local server of the in-game checks lives in `run/`, which git ignores.
- The checks of the load belong to the owner as well, at the lot that delivers what they show: a 16 × 9 screen
  that shows noise, for the bundles (P12, lot 5); a throttled client, for the memory of the server (P5, lot 11);
  the tick time with and without a screen (lot 11). "The in-game measure" of [performance.md](performance.md)
  says what each run records.
- Before a release, the owner also checks, on Spigot, Paper, Leaf and Folia, on the oldest and the newest Minecraft
  version of the range: a screen shows; it survives a disconnection, a world change and a respawn; two players see
  two different contents.

## Benchmarks

A kernel ships with its benchmark and its allocation test from its first commit, on the simple implementation:
that run is the baseline. The list of the kernels and of their benchmarks, the threshold that refuses a slower
change (P14) and the table "Measured" are in [performance.md](performance.md). This section holds the shape of a
benchmark and of an allocation test.

- A benchmark lives in the `jmh` source set of the module it measures, in the package of the kernel, and is named
  `<Kernel>Benchmark`. The `jmh` source set sees the `testFixtures` of its module.
- JMH imposes two deviations from [java.md](java.md): a benchmark class is `public` and never `final`, and its
  `@Param` fields are `public` and never `final`. Nothing else is relaxed: the Javadoc, the names, the blank lines
  and nullness apply.
- State is `@State(Scope.Thread)`, built in `@Setup(Level.Trial)` with a fixed seed. Never `Level.Invocation`.
- Inputs are fields, never constants, and the result is returned or given to a `Blackhole`: otherwise the JIT
  compiler folds the work away.
- A kernel that changes its input alternates between two inputs, so that every call does the same work.
- A benchmark that settles a choice of design measures the candidates side by side, in one class:
  `CanvasLayoutBenchmark` compares the tile order and the map order of the canvas at lot 3
  ([architecture.md](architecture.md)).
- Sizes are `@Param`s and real: 1, 12 and 144 maps (1 × 1, 4 × 3, 16 × 9). Content is a `@Param` too: 0 %, 5 %, 40 % and
  100 % of tiles changed for the engine; a photograph, a flat drawing and noise for the conversion. Never a frame
  of one colour: it keeps the tables in the cache of the processor and measures nothing.
- `@Fork(3)`, `@Warmup(iterations = 5, time = 1)`, `@Measurement(iterations = 10, time = 1)`,
  `@BenchmarkMode(Mode.AverageTime)`, in microseconds per call. A call is one frame of one group.
- Every run has the `gc` profiler: `gc.alloc.rate.norm`, the bytes allocated per call, is part of the result. A
  kernel shows 0.
- Run one benchmark, alone on the machine, with no other Gradle task:
  `./gradlew :<module>:jmh -Pjmh.includes=<Kernel>Benchmark`. The run writes
  `<module>/build/results/jmh/results.json`. That file is never committed.
- The line that goes to the table "Measured" of [performance.md](performance.md) gives the benchmark, its
  parameters, the score and its error, the bytes per call, the commit, the JDK, the processor and the date.
- Benchmarks never run in `check`, in a hook or in a workflow: a shared runner is too noisy to measure. `check`
  only compiles them; the Gradle wiring is in "The benchmarks" of [build.md](build.md).

```java
/** Measures the comparison of a frame to the canvas, tile by tile. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class TileDiffBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of the tiles that differ between the two frames, in percent. */
    @Param({"0", "5", "40", "100"})
    public int changedPercent;

    private byte[] canvas = new byte[0];
    private byte[] first = new byte[0];
    private byte[] second = new byte[0];
    private boolean flip;

    /** Builds the two frames and the canvas. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);

        first = FrameFixtures.noise(maps, random);
        second = FrameFixtures.withChangedTiles(first, changedPercent, random);
        canvas = Arrays.copyOf(first, first.length);
    }

    /**
     * Compares one frame to the canvas, map by map.
     *
     * @return the number of tiles that changed
     */
    @Benchmark
    public int diff() {
        byte[] frame = flip ? first : second;
        flip = !flip;

        int changed = 0;
        for (int map = 0; map < maps; map++) {
            changed += Long.bitCount(TileDiff.changedTiles(canvas, frame, map * MAP_BYTES));
        }

        return changed;
    }
}
```

The arrays start empty because NullAway refuses a non-null field that no constructor sets; `build` replaces them
before the first call.

### Allocation tests

Each kernel of [performance.md](performance.md) has one test that proves it allocates nothing: the test warms the
kernel up, then reads the bytes that the thread allocated around a run of calls. The bean is
`com.sun.management.ThreadMXBean`, a supported API of the JDK that the tests alone use.

```java
@Test
void comparesAndCopiesWithoutAllocating() {
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    var random = new SplittableRandom(42);
    byte[] first = FrameFixtures.noise(1, random);
    byte[] second = FrameFixtures.withChangedTiles(first, 40, random);
    byte[] canvas = Arrays.copyOf(first, first.length);

    for (int i = 0; i < WARM_UP_CALLS; i++) {
        TileDiff.changedTiles(canvas, (i & 1) == 0 ? second : first, 0);
    }

    long before = threads.getCurrentThreadAllocatedBytes();
    for (int i = 0; i < MEASURED_CALLS; i++) {
        TileDiff.changedTiles(canvas, (i & 1) == 0 ? second : first, 0);
    }
    long allocated = threads.getCurrentThreadAllocatedBytes() - before;

    assertThat(allocated).isLessThan(ALLOWED_BYTES);
}
```

- The frame alternates between two inputs, so that every call compares and copies.
- `WARM_UP_CALLS` (20,000), `MEASURED_CALLS` (1,000) and `ALLOWED_BYTES` (1,000, the noise of the measure itself)
  are constants of the test class, and starting values: lot 3 settles them.
- The allocation test ships in the commit that adds the kernel, with its benchmark.

## What holds these rules

| Rule | Held by |
|---|---|
| no server, no MockBukkit, no mocking library, no property-based testing library | the version catalog and the Gradle classpath: none of them is a dependency, and a new dependency is the owner's call |
| the shape of a test; a fake written by hand; determinism; no switch in production code for a test | review by the task reviewer ([workflow.md](workflow.md)) |
| test first, or the named proof of the task | the report of the implementer, read by the task reviewer |
| a failing test is corrected, never deleted, disabled or loosened | review: `@Disabled` and a loosened assertion are findings |
| a test neither hangs nor allocates without a bound | the default timeout and the bounded heap of the test task ([build.md](build.md)) |
| the tests pass on Java 21 and on Java 25 | `check` ([build.md](build.md)) |
| a refusal, a timeout or a cleanup has its test | review, against the tables of "Failure paths" |
| an architecture rule is not silenced on an empty module | review: `allowEmptyShould(true)` on each rule, nothing in `archunit.properties` |
| a kernel allocates nothing | the allocation test of the kernel |
| a benchmark compiles | `compileJmhJava` in `check` |
| the numbers of a benchmark | the table "Measured" of [performance.md](performance.md) and review |
| an in-game check is never reported as verified | review, and the owner |

## To confirm

These points are not verified. Each one names the lot or the check that settles it; until then no code relies on
it without that check.

- ArchUnit fails a rule that matches no class unless the rule ends with `allowEmptyShould(true)`, and the form of
  `@ArchTest` on a static field: lot 1, on the version of the catalog.
- The name of the JUnit parameter of the default timeout, `junit.jupiter.execution.timeout.default`: lot 1.
- JMH requires a benchmark class that is neither `final` nor package-private, and `@Param` fields that are neither
  `final` nor `private`: lot 1, on the version of the catalog.
- The wiring of `-Pjmh.includes`, which the `me.champeau.jmh` plugin does not provide as such, and the support of
  that plugin for the Gradle version of lot 1: lot 1.
- NullAway accepts the fields of a benchmark state once they have an initial value: first build of lot 3.
- The margin of the allocation test (`ALLOWED_BYTES`) is stable on the runners of the CI and on both JVMs: lot 3.
