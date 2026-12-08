# Architecture

This page holds the structure of the project: the words, the modules and their dependencies, who implements the API,
the flow of a frame, the life of a viewer, the threads, the packages, the wiring, and the table of what holds each
rule of the layout and of the code.

## The words

One word per concept, in every page, every Javadoc, every log and every message.

| Term | Meaning |
|---|---|
| screen | a wall of maps in packet-only item frames, created through the API |
| map | one Minecraft map of 128 × 128 pixels |
| tile | a square of 16 × 16 pixels of a map, 64 per map; the unit of change detection |
| frame | one image of a content, indexed: one byte per pixel, each byte an index of the palette |
| item frame | the Minecraft entity that shows one map; never shortened to "frame"; package `itemframe` |
| palette | the table of the map colours of a Minecraft version (`MapPalette`) |
| geometry | where a screen stands: world, origin block, facing, size in maps (`ScreenGeometry`) |
| layout | the geometry of a screen with the entity id and the map id of each of its maps (`ScreenLayout`) |
| canvas | the current frame of a content group, complete |
| content group, group | the viewers of one screen that share a resolved source, and their canvas |
| player | a person connected to the server |
| viewer | a player who receives a screen: one player on two screens is two viewers |
| client | the game program of a player |
| source | a `ContentSource` of the API |
| resolved source | a source once its template variables are replaced for one player |
| global source | the source every player sees on a screen, unless a per-player source replaces it |
| per-player source | the source that replaces the global source of a screen for one player |
| resolver | what turns one kind of source into a frame provider |
| frame provider | what gives the frames of a source to the engine, pulled or pushed (`FrameProvider`) |
| dirty tile, dirty set | a tile that a viewer has not received in its current state; the set of those tiles |
| patch | a rectangle of indices to write on one map (`MapPatch`) |
| bundle | the group of packets that the client applies in one tick |
| transport | the interface through which `core` sends, implemented by `backends/bukkit` (`Transport`) |
| task scheduler | the interface through which the engine reaches a server thread (`TaskScheduler`) |
| snapshot | an immutable copy of a state, made by the thread that owns the state |
| byte budget | the bytes a viewer may receive per second |
| block | a Minecraft block; a block of the format is always written "`.vf` block" |
| server thread | a thread that runs the game: the main thread on Spigot and Paper, a region thread on Folia |
| ticker | the injected source of monotonic time (`Ticker`, `long nanos()`) |
| clock thread | the thread that finds the groups whose frame is due; "clock" never names the time |
| kernel | a loop over pixels or over tiles |
| bootstrap | the class of `backends/bukkit` that builds the engine |
| plugin class | the `JavaPlugin` of `vision-display` |
| composition root | a place that builds objects and hands them to constructors; there are three |
| the owner | the person who owns the project |
| owner class, owning plugin | the class that holds a mutable state; the plugin that created a screen |
| administrator | the person who installs and configures the plugin |
| operator | a player with the operator status of the game |
| limit | a bound that the administrator sets in `config.yml` |
| constant | an internal value of the code, `static final` |
| lot | one entry of `ROADMAP.md`; lot `n` is milestone `n - 1` of the design |
| controller, implementer, reviewer | the roles of the `execute` skill ([workflow.md](workflow.md)) |

## The modules

| Module | Gradle path | Root package | Role |
|---|---|---|---|
| `api/` | `:api` | `party.maigo.visiondisplay.api` | the public contract: interfaces, values, events, exceptions, Javadoc. No engine logic ([api.md](api.md)) |
| `core/` | `:core` | `party.maigo.visiondisplay.core` | the engine on indexed frames: palettes, geometry, canvas, tiles, content groups, viewers, clock thread, the `.vf` reader and writer |
| `media/` | `:media` | `party.maigo.visiondisplay.media` | image to indexed frame: decoding, scaling, colour conversion, dithering, GIF, files, URLs |
| `backends/bukkit/` | `:backends:bukkit` | `party.maigo.visiondisplay.backend.bukkit` | Spigot: the implementation of the API, the PacketEvents transport, packet-only item frames, player tracking, `BukkitTaskScheduler`, the bootstrap |
| `backends/paper/` | `:backends:paper` | `party.maigo.visiondisplay.backend.paper` | Paper, Leaf, Folia: `RegionTaskScheduler` |
| `vision-display/` | `:vision-display` | `party.maigo.visiondisplay.plugin` | the plugin jar: plugin class, `plugin.yml`, commands, settings, persisted screens, messages |
| `cli/` | `:cli` | `party.maigo.visiondisplay.cli` | the command line: arguments, FFmpeg, progress |

Only `party.maigo.visiondisplay.api` is public. Every other package is annotated with `@ApiStatus.Internal` and
`@NullMarked` in its `package-info.java`; the packages of `api` are annotated with `@NullMarked`.

The example plugin of the first release is no eighth module: it will live in `examples/`, as a separate Gradle build
that compiles against the published artifact of `api`.

## The dependencies

Each module depends on the entries of its row and on nothing else. A new entry is a decision of the owner.

| Module | `api(...)` | `implementation(...)` | `compileOnly(...)` |
|---|---|---|---|
| `api` | | | Spigot API of the oldest version of the range |
| `core` | `:api` | the zstd library | |
| `media` | `:core` | the image libraries of the version catalog | |
| `backends/bukkit` | `:core` | | Spigot API of the oldest version, PacketEvents, Netty |
| `backends/paper` | `:backends:bukkit` | | Paper API of the oldest version |
| `vision-display` | | `:backends:paper`, `:media` | Spigot API of the oldest version |
| `cli` | | `:media`, `:core` | |

- A dependency between two modules is `implementation` by default. It is `api` only when a type of the dependency
  appears in a signature of the module that declares it: `media` returns `FrameProvider`, a type of `core`, so
  `media` declares `api(":core")`.
- A server API is always `compileOnly`, never `compileOnlyApi`: a module that needs Bukkit declares it itself, so
  `backends/paper` is the one module that sees the Paper API. JSpecify and the JetBrains annotations are
  `compileOnlyApi` in `api`.
- `api` compiles against Bukkit for two things only: `org.bukkit.plugin.Plugin`, the owning plugin of a screen, and
  `org.bukkit.event`, the events.
- `core`, `media` and `cli` depend on no type of Bukkit, of Paper, of PacketEvents, nor on the events of `api`. The
  Gradle rows above leave these types off their classpath; the rule `NO_SERVER_TYPE` keeps a `compileOnly` line
  added later from compiling unnoticed.
- This page only writes "depends on" and "the modules that depend on it": no left, right, above or below.

The versions, the lockfiles and the Gradle files that declare these rows are in [build.md](build.md).

## Who implements the API

| Part of `api` | Implemented in | Reason |
|---|---|---|
| `ScreenService`, `Screen`, `Playback` | `backends/bukkit`, package `service` | their signatures hold `Plugin`, and they fire events |
| the events | fired by `backends/bukkit`, package `event` | an event is a Bukkit `Event` |
| `MapPalette` | `core`, package `palette` | the data of every palette lives in `core` |
| `FrameSink` | `media`, with the resolver of `CustomSource` | `submit(BufferedImage)` needs the image path |
| `VisionDisplay` | `api` itself | one static method that reads the Bukkit `ServicesManager` |

- `core` uses the value types of `api`: `ContentSource` and its variants, `RenderOptions`, `ScreenGeometry`, the
  exceptions. It never names `ScreenService`, `Screen`, an event, nor any type whose signature holds a Bukkit type.
  `core` knows the owning plugin of a screen as an opaque key.
- `core` reports facts through one internal interface, `EngineListener` (package `engine`): a viewer entered, a
  viewer left, a source failed, a playback ended. `backends/bukkit` implements it and turns each fact into an event
  of `api`, under the rules of "Code of other plugins" in [api.md](api.md).
- `VisionDisplay.service()` holds nothing. The plugin class registers the `ScreenService` in the `ServicesManager`
  at enable, and the method reads it there. No static field of the project is mutable, without exception.

```java
/**
 * Returns the screen service of the running plugin.
 *
 * @return the screen service
 * @throws IllegalStateException if Vision Display is not enabled
 * @since 0.1.0
 */
public static ScreenService service() {
    ScreenService service = Bukkit.getServicesManager().load(ScreenService.class);

    if (service == null) {
        throw new IllegalStateException("Vision Display is not enabled");
    }

    return service;
}
```

## The flow of a frame

```
ContentSource (api)  ──resolver──▶  FrameProvider (core)  ──▶  canvas of the content group
                                                                  │ marks the tiles that changed
                                                                  ▼
                                               dirty sets of the viewers ──merge──▶ MapPatch list
                                                                                       │
                                                   Transport.prepare (once per group) ◀┘
                                                                  │
                                                                  ▼
                                   Transport.send (once per viewer): one bundle of map packets
```

- **Resolver.** A resolver turns a `ContentSource` into a `FrameProvider`. `core` owns the resolver of `VideoSource`
  (a `.vf` file is already indexed); `media` owns those of images, GIFs, URLs and `CustomSource`; the plugin class
  registers them at enable.
- **Frame provider.** A `FrameProvider` is pulled (the engine asks for the frame of an instant: video, GIF) or
  pushed (it publishes a frame when it has a new one: image, URL, custom source). A pulled provider answers from
  memory: the video pool reads and inflates ahead, P15 ([performance.md](performance.md)). A frame that arrives
  whole is compared to the canvas, and only the tiles that differ are marked, P16
  ([performance.md](performance.md)).
- **Content group.** A group belongs to one screen. Inside a screen, the viewers with the same resolved source
  share one group, so one canvas. Two screens never share a group: their map ids differ. The download and the
  conversion are shared between screens by the cache of `media`, keyed by the resolved source, the render options,
  the target size and the palette.
- **Palette.** The data of every palette is a resource of `core`. The table "server version to palette" lives in
  `backends/bukkit` ([platforms.md](platforms.md)); the bootstrap picks the palette once and hands it to the engine.

### The canvas and the dirty sets

- The canvas of a group is one `byte[]` in tile order, the order of the `.vf` format: tile `n` is the 256 bytes at
  `n × 256`, rows first, with `n = map × 64 + ty × 8 + tx` and `map = row × columns + column`. Applying a tile of a
  `.vf` frame is one copy; comparing a tile is one `Arrays.mismatch`. The patch builder alone turns tiles into the
  rows of a rectangle. A frame that arrives in screen rows (from `media`, from `FrameSink`) is turned into tile
  order once, by the thread that produced it.
- The dirty set of a map is one `long`, bit `ty × 8 + tx`. The dirty set of a screen is a `long[]` of
  `columns × rows`. The mask of a `.vf` frame is that array in little-endian. Never a `java.util.BitSet`, never a
  collection of tile numbers.
- A group keeps one dirty set for all its viewers that are up to date, and one per late viewer. A frame adds its
  mask to the shared set once, and to each late set. The patches of the shared set are built once per frame and
  sent to every viewer that is up to date. A viewer skipped because its transport is not writable, or cut by its
  byte budget, leaves the shared set with a copy of it, and joins it again when its own set is empty.
- The tile order is the starting layout. `CanvasLayoutBenchmark` confirms it at lot 3 against the map order
  (`map × 16384 + y × 128 + x`) on three operations: apply, compare, build patches. Its numbers go to the table
  "Measured" of [performance.md](performance.md).

### The patch and the transport

A `MapPatch` holds a map id, `x`, `y`, a width, a height and the indices. It is a `final` class, never a record: it
holds an array, and no record of the project holds one. It has no `equals` nor `hashCode`, and its Javadoc says who
writes the array and until when it may be read. `core` never builds a packet.

The transport takes patches in two steps, so that the work common to the viewers of a group is done once:

```java
interface Transport {
    void spawnItemFrames(UUID viewer, ScreenLayout layout);

    void destroyItemFrames(UUID viewer, ScreenLayout layout);

    boolean isWritable(UUID viewer);

    PreparedPatches prepare(List<MapPatch> patches);

    int send(UUID viewer, PreparedPatches prepared, int from, int count);
}
```

- The model shows the signatures only: the interface is `public`, since `backends/bukkit` implements it, and each
  method has its Javadoc.
- `prepare` runs once per group and per frame; `send` runs once per viewer and returns the bytes it wrote.
- `from` and `count` select a part of the prepared patches: a viewer whose byte budget is short receives some
  rectangles now and the rest later, P5 ([performance.md](performance.md)).
- `PreparedPatches` is opaque to `core` and is closed at the end of the turn of the group.
- The first PacketEvents transport builds the packet wrappers in `prepare` and encodes them per viewer in `send`.
  Encoding once in `prepare` and writing a retained duplicate of each buffer per viewer is an optimisation: it
  comes with its numbers (P14, [performance.md](performance.md)) and its in-game check with ViaVersion.

## The life of a viewer

A viewer is one player for one screen, in one of three states:

| State | The client has | The engine |
|---|---|---|
| absent | nothing | does nothing |
| active | the item frames and the maps | sends the dirty tiles at each frame |
| paused | the item frames and the maps, as they were | sends nothing; the tiles that change stay dirty |

- **Absent to active.** The player comes within the view distance. The item frames are spawned and every tile is
  dirty.
- **Active to paused.** The player is beyond the update distance, or behind the plane of the screen, or its
  transport is not writable, or its byte budget is empty. Back to active, the viewer receives its dirty tiles from
  the current canvas: the current state, never the frames it missed, P4 ([performance.md](performance.md)).
- **To absent.** The player goes beyond the view distance, changes world, respawns or quits. Beyond the view
  distance the item frames are destroyed. A respawn and a world change empty the client: the viewer is absent and
  enters again, with every tile dirty.
- **A change of source.** A viewer whose resolved source changes moves to another group of the same screen, and
  all its tiles are dirty.
- **An empty group.** A group without a viewer is destroyed after a grace delay. A global video without a viewer
  decodes nothing: its position follows the ticker, and decoding starts again from the previous key frame when a
  viewer returns, P11 ([performance.md](performance.md)).
- **A per-player source.** It stays until `clearSource` or the removal of the screen ([api.md](api.md)). The group
  of an offline player is destroyed after the grace delay like any other; the entry of the player remains, P20
  ([performance.md](performance.md)).

The three culling tests (view distance, update distance, side of the screen) read a snapshot of the position of
the player, sampled on its server thread ([platforms.md](platforms.md)). The cadences of the sampling, the
hysteresis and the grace delay are in "Constants to tune" of [performance.md](performance.md).

## The threads

This table is the one list of the threads; [performance.md](performance.md) holds the rules of the load and refers
to it.

| Thread | Kind and name | Runs | Never does |
|---|---|---|---|
| server threads | the main thread, or the region threads on Folia; owned by the server | position sampling, Bukkit API calls, commands, a cancellable event fired by a caller on that thread, `onEnable` and `onDisable` | I/O, decoding, a wait on a future; the two bounded exceptions of `onEnable` and `onDisable` are in [platforms.md](platforms.md) |
| clock thread | one platform thread, `VisionDisplay-clock` | finds the groups whose frame is due, hands each to the broadcast pool, parks until the earliest due time | any work on pixels, a send, I/O |
| broadcast pool | platform threads, `VisionDisplay-broadcast-<n>`, `engine.broadcast-threads` of them | the turn of a group: applies a frame to the canvas, builds the patches, calls `prepare` and `send` | blocking I/O, reading or inflating a `.vf` file, decoding, code of another plugin |
| video pool | platform threads, `VisionDisplay-video-<n>` | reads and inflates the `.vf` frames ahead of the playback, into a bounded read-ahead | a send, work on a canvas |
| media pool | platform threads, `VisionDisplay-media-<n>`, bounded, with a bounded queue | decoding, scaling, colour conversion, dithering | network waits, code of another plugin |
| virtual threads | one named executor, `VisionDisplay-io-<n>` | HTTP requests, file reads and writes, the producer of a `CustomSource` | CPU-bound loops |
| events thread | one platform thread, `VisionDisplay-events`, with a bounded queue | fires the events that cannot be cancelled, in order ([api.md](api.md)) | engine work, a wait on the engine |
| network threads | Netty threads, owned by the server | the packet listener: reads the type of an outbound packet, notes the player of a `Respawn`, returns | a lock, a call into the engine, a log, an exception, an allocation per packet |

- One group is processed by one thread at a time, P6 ([performance.md](performance.md)); the scheduling state
  machine that guarantees it is "The turn of a group" of that page.
- Every thread and executor of the plugin is named as above, started at enable and stopped at disable, P8
  ([performance.md](performance.md)); the order of the stop is in "The life of the plugin" of
  [platforms.md](platforms.md).
- The size of the broadcast pool is the setting `engine.broadcast-threads`. The sizes of the other pools, of the
  read-ahead of the video pool and of the queue of the events thread are in "The threads" and "Constants to tune"
  of [performance.md](performance.md).

## The packages

Packages are cut by subject. The first layout, which the spec of a lot may extend:

- `api`: the root package (`VisionDisplay`, `ScreenService`, `Screen`, `ScreenSpec`, `ScreenGeometry`,
  `ScreenFacing`, `ScreenStats`), `source`, `playback`, `palette`, `event`, `exception`.
- `core`: `palette`, `geometry`, `tile`, `canvas`, `group`, `viewer`, `provider` (`FrameProvider`, the registry of
  the resolvers, the resolver of `VideoSource`), `transport` (`Transport`, `MapPatch`), `schedule` (`Ticker`,
  `TaskScheduler`, the clock thread), `engine` (the engine, `EngineSettings`, `EngineListener`), `format` (the
  `.vf` reader and writer).
- `media`: `decode`, `scale`, `quantize`, `dither`, `gif`, `file`, `url`, and the resolvers of the sources it
  decodes, each in the package of its subject; `MediaSettings` in the root package.
- `backends/bukkit`: `transport`, `itemframe` (the packet-only item frames), `tracking`, `schedule`, `version`,
  `service` (the implementation of the API), `event` (the events fired from `EngineListener`), `bootstrap`.
- `backends/paper`: `schedule` (`RegionTaskScheduler` and its provider).
- `vision-display`: the root package (the plugin class and the `System.Logger` adapter, nothing else), `command`,
  `settings`, `storage` (the persisted screens), `message`.
- `cli`: the root package (`main`), `command`, `ffmpeg`, `progress`.

A module declares the record of the settings it consumes: `EngineSettings` in `core`, `MediaSettings` in `media`.
The package `settings` of the plugin reads the YAML files and builds those records; no module that the plugin
depends on sees a file or a key name.

A subject that grows gets sub-packages. A package never becomes a catch-all package named `util`, `common`,
`helper`, `impl`, `model` or `manager`.

## Where a piece of code goes

| Addition | Module |
|---|---|
| a type that a third-party plugin uses | `api`, with its Javadoc |
| logic on palette indices, tiles, viewers, timing | `core` |
| anything that reads a `BufferedImage`, a URL or an image file | `media` |
| a packet, a Bukkit listener, a scheduler call, an event to fire | `backends/bukkit` |
| a type that exists only on Paper or Folia | `backends/paper` |
| a command, a configuration key, a message | `vision-display` |
| a value that changes with the Minecraft version | a version table in `backends/bukkit`, with its test |
| the data of a palette | a resource of `core` (`palette`) |
| a byte of the `.vf` format | `core` (`format`), `docs/vf/` and the reference files, in the same commit |

A type is declared in the module that uses it. A type that two modules use moves to the nearest module both depend
on, never to a new "common" module.

## The wiring

Three composition roots build the object graph, and nothing else does:

- the bootstrap of `backends/bukkit` builds the engine of `core`, picks the palette and the `TaskScheduler`, and
  plugs the PacketEvents transport;
- the plugin class of `vision-display` loads the settings, calls the bootstrap, registers the resolvers of `media`,
  registers the `ScreenService`, the listeners and the commands, and restores the persisted screens;
- `main` of `cli` builds the commands of the command line.

Every other class receives its collaborators through its constructor. No class calls `new` on a collaborator it
could have received, looks one up in a registry, or reads `VisionDisplay.service()`: a command receives the
`ScreenService`.

The plugin class delegates `onEnable` to one method that builds every object once, in order. The names of this
model are fixed by the spec of lot 5:

```java
static StartedPlugin start(JavaPlugin plugin) {
    Path folder = plugin.getDataFolder().toPath();
    System.Logger logger = new PluginSystemLogger(plugin.getLogger());
    PluginSettings settings = SettingsLoader.load(folder);
    Messages messages = MessagesLoader.load(folder);

    BukkitEngine engine = BukkitBootstrap.start(plugin, settings.engine(), logger);
    engine.resolvers().register(new ImageResolver(settings.media(), engine.mediaExecutor(), logger));

    ScreenService service = engine.service();
    plugin.getServer().getServicesManager().register(ScreenService.class, service, plugin, ServicePriority.Normal);

    Replies replies = new Replies(engine.scheduler(), messages);
    ScreenStorage storage = new ScreenStorage(folder, service, logger);
    CommandRegistration.register(plugin, service, replies, storage);
    storage.restore();

    return new StartedPlugin(engine, storage);
}
```

The order of the steps, what each step registers for its stop, and what happens when a step fails are in "The life
of the plugin" of [platforms.md](platforms.md).

- **Commands.** A class of the package `command` depends on neither `core`, `media` nor a backend. It reaches the
  engine through `api`, and the packages `message`, `settings` and `storage` of the plugin for the rest. The plugin
  class hands it a reply object built on `TaskScheduler`, which sends a message to a sender on the right thread. A
  command keeps the UUID of its sender, never the `CommandSender`. `/vd reload` receives a `Runnable` built by the
  plugin class: no command reaches the settings loader or the engine itself.
- **Bootstrap.** The bootstrap is one public class with one static method:

```java
/**
 * Builds the engine for the running server.
 *
 * @param plugin the plugin class, owner of the tasks and of the listeners
 * @param settings the settings of the engine
 * @param logger the logger of the plugin
 * @return the started engine and its service
 */
public static BukkitEngine start(Plugin plugin, EngineSettings settings, System.Logger logger) {
    TaskScheduler scheduler = pickScheduler(plugin);
    MapPalette palette = PaletteTable.paletteOf(runningVersion());
    Transport transport = new PacketEventsTransport(PacketEvents.getAPI());

    BukkitEvents events = new BukkitEvents(plugin, logger);
    Engine engine = new Engine(settings, palette, transport, scheduler, System::nanoTime, events, logger);

    return new BukkitEngine(engine, new BukkitScreenService(engine, events), scheduler);
}
```

- **Scheduler.** The scheduler is picked like this, and nowhere else:

```java
static TaskScheduler pickScheduler(Plugin plugin) {
    ClassLoader loader = plugin.getClass().getClassLoader();

    if (!hasRegionSchedulers(loader)) {
        return new BukkitTaskScheduler(plugin);
    }

    return ServiceLoader.load(TaskSchedulerProvider.class, loader)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("region schedulers found, Paper backend missing from the jar"))
            .create(plugin);
}

private static boolean hasRegionSchedulers(ClassLoader loader) {
    try {
        Class.forName("io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler", false, loader);
        return true;
    } catch (ClassNotFoundException absent) {
        return false;
    }
}
```

  - `TaskSchedulerProvider` is an interface of `backends/bukkit` (package `bootstrap`). `backends/paper` implements
    it and names it in `META-INF/services/party.maigo.visiondisplay.backend.bukkit.bootstrap.TaskSchedulerProvider`.
  - `ServiceLoader` always receives the class loader of the plugin: the context class loader of a server thread
    belongs to the server.
  - The tested class is `GlobalRegionScheduler`, present on Paper, Leaf and Folia. A class that exists on Folia
    alone would give `BukkitTaskScheduler` to Paper and Leaf.
  - When the region schedulers exist and no provider is found, the bootstrap throws and the plugin does not enable:
    `BukkitTaskScheduler` never runs on Folia.
  - The provider is the one class built outside the composition roots, and this `catch` is the one place where an
    exception decides. Both are exceptions to [java.md](java.md), kept to these lines.
  - A unit test of `backends/paper` loads the provider through `ServiceLoader`; `verifyPluginJar`
    ([build.md](build.md)) asserts that the service file is in the plugin jar.

## Interfaces

An interface exists for one of the four reasons of L12 ([AGENTS.md](../../AGENTS.md)). The reasons, the model of
`Ticker` and the examples of an interface that is justified and of one that is not are in "Types" of
[java.md](java.md).

- The interfaces that cross a module boundary are `Transport`, `TaskScheduler`, `FrameProvider` and
  `EngineListener`.
- `Ticker` lives in `core` (package `schedule`), and its fake, `ManualTicker`, in the test fixtures of `core`
  ([tests.md](tests.md)).

## Assumptions checked

Lot 1 checks four assumptions of the design and writes each answer in this table, with the version tested and the
way it was checked.

| Question | Answer |
|---|---|
| Is the map palette the same on every version of the range, from 1.21 to the newest 26.x? | Yes. All 248 ARGB entries (indices 0–3 transparent; indices 4–247, 244 opaque colours = 61 base colours × 4 shades) match identically between `org.spigotmc:spigot-api:1.21-R0.1-20240807.214924-87` and `io.papermc.paper:paper-api:26.3.build.273-stable`, checked by dumping every `MapPalette` index from both jars (2026-12-08). |
| Does PacketEvents provide the map data, bundle, entity spawn and entity metadata packets on the whole range? | Yes. `com.github.retrooper:packetevents-spigot:2.14.0` (`packetevents-api:2.14.0`) covers `ServerVersion` and `ClientVersion` from `V_1_21` through `V_26_3` and provides `WrapperPlayServerMapData`, `WrapperPlayServerBundle`, `WrapperPlayServerSpawnEntity`, `WrapperPlayServerEntityMetadata`, `WrapperPlayServerDestroyEntities`, `WrapperPlayServerRespawn` and `EntityTypes.GLOW_ITEM_FRAME`, checked with `javap` on `packetevents-api-2.14.0.jar` (2026-12-08). |
| Are the metadata indices of the item frame stable over the range, or known for each version? | Known for each version, with one shift at `1.21.6`. `Entity` flags remain at index `0` (bit `0x20` = invisible) across `1.21`–`26.3`, and `GlowItemFrame` adds no fields beyond `ItemFrame`. From `1.21` to `1.21.5`: `Item` = `8`, `Rotation` = `9`. From `1.21.6` to `26.3`: `HangingEntity` inserts `Direction` at index `8`, so `Item` = `9`, `Rotation` = `10`. The `floorEntry` table of `backends/bukkit` (L16) holds `1.21` and `1.21.6`. Checked against Minecraft Wiki `Java_Edition_protocol/Entity_metadata` and ViaVersion `EntityPacketRewriter1_21` through `EntityPacketRewriter26_3` (2026-12-08). |
| Does a pure-Java zstd library read checksummed frames as a stream, from Java 21 to the newest JVM, without `Unsafe` and without a JVM flag, and refuse a window over its bound before allocating? | Yes, with RFC 8878 frame-header pre-validation for the 8 MiB bound as S9 specifies. `org.replikativ:zstd-java:0.1.16` contains no `sun.misc.Unsafe`, no `jdk.internal`, no native code and needs no JVM flag (checked with `javap -c -p` across all classes). `ZstdJavaOutputStream` writes and `ZstdJavaInputStream` reads checksummed frames as a stream and rejects corrupted checksums on both JDK 21 and JDK 25 (`ZstdSupportTest`). Because `ZstdFrameDecompressor.readFrameHeader` allows windows up to `Integer.MAX_VALUE` and `ZstdJavaInputStream` exposes no window cap, the `.vf` reader validates the 2–14 byte RFC 8878 frame header against the 8 MiB bound before creating `ZstdJavaInputStream` (`ZstdSupportTest`, 2026-12-08). |

A "no" changes the design: the agent that finds one stops and asks the owner.

## The design and the roadmap

- The decisions behind this page (scope, format, sketch of the API, milestones) are in the design document,
  `~/.cache/vision-display/scratchpad/specs/2026-12-08-vision-display.md`. The lots agreed but not built are in
  `ROADMAP.md`, at the root of the working copy.
- Neither file is committed: a fresh clone holds neither. An agent that does not find one of them stops and asks
  the owner; it never rebuilds one from these pages.
- When this page and the design disagree, the agent asks the owner: one of the two is wrong.

## The rules and what holds them

Each module has one architecture test, in `src/test/java/.../architecture/`: `ApiArchitectureTest`,
`CoreArchitectureTest`, `MediaArchitectureTest`, `BukkitBackendArchitectureTest`, `PaperBackendArchitectureTest`,
`PluginArchitectureTest`, `CliArchitectureTest`. A new boundary rule goes there, in the commit that needs it.

The rules that every module shares live in one class, `LayoutRules`, in the test fixtures of `api`, which are never
published. Each architecture test runs them on its own packages and adds its boundary rules.

| Rule | Held by |
|---|---|
| L1: a module depends on the modules of its row only | the Gradle classpath |
| L2, L3: `core`, `media` and `cli` depend on no type of `org.bukkit..`, `io.papermc..`, `com.github.retrooper..`, `io.github.retrooper..`, nor of `party.maigo.visiondisplay.api.event..` | `NO_SERVER_TYPE` in `CoreArchitectureTest`, `MediaArchitectureTest` and `CliArchitectureTest` |
| L2: `core` never depends on `java.awt..`, `javax.imageio..`, `java.net.http..` | `CoreArchitectureTest` |
| L4: PacketEvents is called from `backends/` alone | the Gradle classpath: PacketEvents is `compileOnly` in `backends/bukkit` alone |
| L4: a class of `plugin.command..` depends on neither `core..`, `media..` nor `backend..` | `COMMANDS_REACH_THE_ENGINE_THROUGH_THE_API` in `PluginArchitectureTest` |
| L5: no type of `org.bukkit.scheduler..` outside `BukkitTaskScheduler` | `BUKKIT_SCHEDULER_HAS_ONE_USER` in `BukkitBackendArchitectureTest` and `PluginArchitectureTest` |
| L5: no region scheduler outside `backends/paper` | the Gradle classpath: the Paper API is `compileOnly` there alone |
| L6: no `net.minecraft..`, `org.bukkit.craftbukkit..`, `java.lang.reflect..`, `sun..`, `jdk.internal..` | `LayoutRules.SERVER_INTERNALS` in every module |
| L6: `io.netty..` in the transport class alone, and no Netty handler | `LayoutRules.SERVER_INTERNALS` in every module, with the transport class as its one exception in `BukkitBackendArchitectureTest` |
| L6: `Class.forName`, both overloads, in the bootstrap alone | an architecture test in each module |
| no type of `net.kyori..` in any module ([platforms.md](platforms.md)) | `LayoutRules.NO_ADVENTURE` |
| no listener of `PlayerMoveEvent` ([platforms.md](platforms.md)) | `BukkitBackendArchitectureTest` and `PluginArchitectureTest` |
| L7: no `ProcessBuilder`, `Process` nor `Runtime.exec` outside `cli` | an architecture test in each module |
| L8: `api` depends on `api`, `java..`, `org.bukkit..`, JSpecify and the JetBrains annotations only | `API_IS_SELF_CONTAINED` in `ApiArchitectureTest` |
| L8: every package is `@NullMarked`; every package outside `api` is `@ApiStatus.Internal` | `LayoutRules.PACKAGES_ARE_MARKED` |
| L9: no catch-all package | `LayoutRules.NO_DRAWER_PACKAGE` |
| L9: one top-level type per file | Error Prone `MultipleTopLevelClasses` |
| no cycle between packages | `LayoutRules.freeOfCycles` |
| L10: package-private by default | review; `PluginArchitectureTest` and `CliArchitectureTest` check that a `public` type of `backend..`, `plugin..` or `cli..` is used from another package |
| L11: no static mutable state | `LayoutRules.STATIC_FIELDS_ARE_FINAL`, Error Prone `NonFinalStaticField` |
| L11: wiring by hand, three composition roots | review |
| L12: no `Impl` suffix, no `I` prefix | `LayoutRules.NO_PATTERN_NAME` |
| L12: no interface with one implementation | review |
| L13: no array in a record | Error Prone `ArrayRecordComponent` |
| L13: no `default` branch on an enum | Error Prone `UnnecessaryDefaultInEnumSwitch` |
| L13: no `default` branch on a sealed type | review |
| L14: a change of the format changes `docs/vf/`, the reference files and their tests | the tests of the reference files ([tests.md](tests.md)) and review |
| L15: `core` and `media` read no configuration file | the Gradle classpath: neither a YAML library nor Bukkit is there |
| L16: one table per subject, each with its unit test | review |
| classes are `final` | `LayoutRules.CLASSES_ARE_FINAL` |
| fields are `private` | `LayoutRules.FIELDS_ARE_PRIVATE` |
| fields are `final` | Error Prone `FieldCanBeFinal` and review |
| no `java.io.File`, `Date`, `Calendar`, `ThreadLocal`, Java serialization, `Vector`, `Hashtable`, `StringBuffer` | `LayoutRules.BANNED_JDK_TYPES` |
| no `get` prefix on an accessor, apart from the methods a supertype imposes and the static `getHandlerList()` of an event, which Bukkit imposes ([java.md](java.md), "What the platform imposes") | `LayoutRules.NO_GET_PREFIX` |
| no `System.out` and no `System.exit` outside `cli` | Error Prone `SystemOut` and `SystemExitOutsideMain` |
| no wildcard import | Error Prone `WildcardImport` |
| no `synchronized` method | `LayoutRules.NO_SYNCHRONIZED_METHOD` |
| no `synchronized` block | review |
| nullness | NullAway |
| nothing is swallowed | Error Prone `EmptyCatch` and review |
| Javadoc of `api` | `-Xdoclint:all -Werror` in `:api:javadoc` |
| Javadoc outside `api`; no `//` comment without a reason; no `TODO` | review |

The rules of the load and of the security have their own tables, "What holds these rules", at the end of
[performance.md](performance.md) and of [security.md](security.md). Those tables name the calls that the
architecture tests refuse for P1, P3, P4, P8, P19, S4, S5, S6 and S10.

An architecture rule is a constant of its test class:

```java
@ArchTest
static final ArchRule NO_SERVER_TYPE = noClasses()
        .should().dependOnClassesThat().resideInAnyPackage(
                "org.bukkit..", "io.papermc..", "com.github.retrooper..", "io.github.retrooper..",
                "party.maigo.visiondisplay.api.event..")
        .allowEmptyShould(true);

@ArchTest
static final ArchRule BUKKIT_SCHEDULER_HAS_ONE_USER = noClasses()
        .that().doNotHaveSimpleName("BukkitTaskScheduler")
        .should().dependOnClassesThat().resideInAPackage("org.bukkit.scheduler..")
        .allowEmptyShould(true);
```

- Every rule ends with `.allowEmptyShould(true)`, rule by rule: the modules of lot 1 hold no class, and a rule
  without a matching class would fail.
- Never set `archRule.failOnEmptyShould` in `archunit.properties`: one line there would silence every rule at once.
- A rule names its packages through the constants of its test class, never through a string typed twice: a
  misspelt package would leave a rule empty and passing.
- A rule held by review alone is checked by the task reviewer ([workflow.md](workflow.md)).

## To confirm

These points are not verified. Each one names the lot or the in-game check that settles it; until then no code
relies on it without that check.

- Tile order of the canvas against map order: `CanvasLayoutBenchmark`, lot 3.
- Whether the client keeps the data of a map when its item frame is destroyed. If it does, a viewer that returns
  within the view distance could keep its dirty set and skip the full resend. Until an in-game check at lot 5 shows
  it, a viewer that returns receives everything.
- Whether one encoded buffer suits every viewer of a group when ViaVersion is present: in-game check, with the
  optimisation of `prepare`.
- The context class loader of a server thread on Spigot, Paper and Folia: in-game check at lots 5 and 6. The
  bootstrap passes the class loader of the plugin in every case.
- The thread on which PacketEvents calls an outbound packet listener, on each platform: lots 5 and 6.
- Whether Bukkit unregisters the services of a plugin when it is disabled: lot 5. Until then the plugin class
  unregisters the `ScreenService` itself.
- ArchUnit: the failure of a rule without a matching class, and the fact that only the `synchronized` modifier of a
  method is visible, never a `synchronized` block: lot 1, on the version of the catalog.
- Error Prone: the names and the default severity of `MultipleTopLevelClasses`, `WildcardImport`,
  `NonFinalStaticField`, `FieldCanBeFinal`, `UnnecessaryDefaultInEnumSwitch`, `SystemOut`, `SystemExitOutsideMain`,
  `ArrayRecordComponent` and `EmptyCatch`: lot 1, on the version of the catalog.
