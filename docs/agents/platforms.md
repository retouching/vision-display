# Platforms

One jar runs on Spigot, Paper, Leaf and Folia, from Minecraft 1.21 to 26.x. This page holds the rules that this
range imposes: the server APIs, PacketEvents, the life of the plugin, its settings, its persisted screens, its
commands and its version tables.

## The range

- Servers: Spigot, Paper, Leaf, Folia.
- Minecraft: 1.21 to 26.x, which means every 1.21.x release and the whole 26.x series. Mojang numbers by year
  since 26.1: there is no 1.22 to 1.26.
- JVM: 21 or newer.
- Required plugin: PacketEvents.

The rules of the range:

- The plugin starts on any 26.x version that PacketEvents can translate, without an extra warning. No upper bound
  is written in the code nor in these pages.
- When PacketEvents does not support the running server version, the plugin logs one line that names the server
  version and the PacketEvents version, then disables itself. It is the one case where the version disables the
  plugin.
- `docs/usage/installation.md`, delivered by lot 5, will list the versions verified in the game.
- `backends/bukkit` compiles against the Spigot API of the oldest version of the range; `backends/paper` against
  the Paper API of that same version. A call to a method that a later version added then fails the compilation.
- Compiling against the oldest API catches a method that is too new, never a method that a later version removed.
  So no deprecated method of a server API is called (`-Xlint:deprecation,removal` is fatal, [build.md](build.md)),
  each backend touches few Bukkit and Paper types, and every change of a backend is listed for an in-game check on
  the oldest and on the newest version available.

## What the plugin never touches

- No NMS (`net.minecraft.*`), no CraftBukkit (`org.bukkit.craftbukkit.*`), no reflection into the server.
- No Netty handler added by the plugin. Every packet goes through PacketEvents wrappers.
- No real entity, no real map: screens exist in packets only. Never call `Bukkit.createMap`, never spawn an entity,
  never write to the world.
- No Adventure anywhere, `backends/paper` included: Spigot has none, and Paper 26.2 moved to Adventure 5 and removed
  methods that the 1.21 jar still has. No type of `net.kyori` appears in any module.
- No Brigadier command API, no `paper-plugin.yml`. `backends/paper` uses the region schedulers of Paper and nothing
  else of its API.

## PacketEvents

- PacketEvents is a plugin of the server. `backends/bukkit` compiles against
  `com.github.retrooper:packetevents-spigot`, `compileOnly`, and reaches its instance with `PacketEvents.getAPI()`.
- The plugin never creates nor stops that instance: no `PacketEvents.setAPI`, no `load()`, no `init()`, no
  `terminate()`. These calls belong to a plugin that bundles PacketEvents; here they would replace or stop the
  instance that every plugin of the server shares.
- `depend` guarantees that PacketEvents is present, never its version: the plugin checks it at enable (see "The
  life of the plugin").
- At disable the plugin unregisters its own packet listener, nothing else.
- No PacketEvents method whose signature holds a `net.kyori` type is called: a signature seen at compile time may
  not exist at run time.
- The backend builds packets for the server version only. PacketEvents translates them for that version, and
  ViaVersion, when present, translates them for older clients afterwards.
- Packets are written with the silent methods of PacketEvents and flushed once per bundle. A bundle is closed at
  `MAX_BUNDLE_PACKETS`, under what the client accepts, and the transport opens the next one in the same task (P12).
  A viewer receives packets only while its connection is in the play state (P5). The rules, the model "The
  transport" and the constant are in [performance.md](performance.md).
- Netty is used for one call: `Channel.isWritable()`, on the channel that PacketEvents gives for a player, in the
  transport class alone. Netty is `compileOnly`, at the version of the oldest server of the range. This is not a
  handler: L6 holds.

## `plugin.yml`

- A classic `plugin.yml`: `name: VisionDisplay` (what a third-party plugin names in its `depend`), `main` (the
  plugin class), `version: '${version}'` (filled by the build), `api-version: '1.21'`, `depend: [packetevents]`,
  `folia-supported: true`.
- No `libraries:` entry: no code is downloaded at run time, S13 ([security.md](security.md)).
- One command, `/visiondisplay` with the alias `/vd`, and one permission per subcommand
  (`visiondisplay.command.<name>`) under `visiondisplay.admin`, granted to operators by default, S12
  ([security.md](security.md)).

## Server threads

- Spigot and Paper have one main thread. Folia has one thread per region, and no main thread.
- Every use of a server thread goes through `TaskScheduler`, which has two implementations:

  | Implementation | Module | Used on | Built on |
  |---|---|---|---|
  | `BukkitTaskScheduler` | `backends/bukkit` | Spigot | `BukkitScheduler` |
  | `RegionTaskScheduler` | `backends/paper` | Paper, Leaf, Folia | the global region scheduler and the entity scheduler |

- The bootstrap picks one of the two with one `Class.forName` and one `ServiceLoader` that receives the class
  loader of the plugin. The code and its rules are in "The wiring" of [architecture.md](architecture.md). On Spigot
  the Paper backend is never loaded; on Folia `BukkitTaskScheduler` is never used.
- Reading a player (position, world, look direction) runs on the scheduler of the entity of that player. Under
  Folia no other thread may read it, P2 ([performance.md](performance.md)). The scheduler also tells the task when
  the player is gone, and the task then stops sampling.
- Positions are sampled by a repeating task per player. No listener of `PlayerMoveEvent` exists: that event fires
  for every movement of every player (P11). The cadences are in "Constants to tune" of
  [performance.md](performance.md).
- A task copies what it reads into an immutable snapshot and returns. It keeps no `Player`, `World`, `Entity` nor
  `Location` after it ends: the engine works with `UUID`s and snapshots (P2).
- A command runs on the thread of its sender. It calls the API, which is thread-safe, and never waits for a future
  (P1): it answers when the future completes, through the reply object (see "Commands and messages").

## Events and listeners

- The events of the API are built and fired by `backends/bukkit` under the rules of [api.md](api.md): the `async`
  flag is passed to the constructor, and an event that cannot be cancelled goes through the events thread.
- The Bukkit listeners of the plugin are registered at enable and unregistered at disable. A listener that only
  observes uses `EventPriority.MONITOR` and `ignoreCancelled = true`.
- A listener records the fact (a join, a quit, a world change) on the server thread and returns; the engine reacts
  on its own threads.
- The packet listener runs on a network thread of the server, for every outbound packet of every player. It tests
  the type of the packet first and builds no object for the others. For a `Respawn` it notes the player and
  returns: no lock, no call into the engine, no log, no exception.
- The body of the packet listener is written so that it cannot throw, and so the model below has no `catch`. A
  call that may throw is wrapped in a `catch` there, and that `catch` alone logs ([java.md](java.md), "Where an
  exception ends").

Write:

```java
@Override
public void onPacketSend(PacketSendEvent event) {
    if (event.getPacketType() != PacketType.Play.Server.RESPAWN) {
        return;
    }

    resets.accept(event.getUser().getUUID());
}
```

Never:

```java
@Override
public void onPacketSend(PacketSendEvent event) {
    logger.log(System.Logger.Level.DEBUG, "outbound packet {0}", event.getPacketType());
    engine.packetSent(event.getUser().getUUID(), event.getPacketType());
}
```

## The screen in packets

- A screen is a wall of `glow_item_frame` or `item_frame` entities, invisible, each holding a filled map with the
  `map_id` component.
- Entity ids come from the counter of the server, through the PacketEvents helper, so they never collide with a
  real entity. Map ids come from a high range that real maps do not reach, set by `engine.map-id-start`.
- The client drops its entities and its map data on a respawn and on a world change. The outbound `Respawn` packet
  is the signal: the viewer goes back to absent and receives everything again
  ([architecture.md](architecture.md), "The life of a viewer").
- The client creates the data of an unknown map when it receives its first map packet: no other packet is needed.
- The update of one frame for one viewer travels in one bundle, so the client applies it in one tick; an update
  larger than `MAX_BUNDLE_PACKETS` takes several bundles, P12 ([performance.md](performance.md)).

## Data that changes with the version

- A value that depends on the Minecraft version (a metadata index of the item frame, which palette a version uses)
  lives in a table of the package `version` of `backends/bukkit`, one table per subject. The palettes themselves
  are data files of `core`.
- The key is `MinecraftVersion`, a record of three numbers (`1.21.4`, `26.3.0`) that compares in the order of the
  releases. The running version is read once, from PacketEvents, never parsed from a Bukkit string.
- A table lists the versions where its value changes, never every version. A lookup takes the entry of the
  greatest key that is not after the running version: `NavigableMap.floorEntry`.
- A version newer than the last key takes the last known entry, and nothing more is logged. A patch release and a
  new 26.x version therefore need no change when no value changed.
- An entry is added only when a value changes, in the commit that brings the in-game check of that version.
- Each table has one unit test that states the value at the oldest version, at each change, and at a version after
  the last key.

Write:

```java
static <T> T valueAt(NavigableMap<MinecraftVersion, T> table, MinecraftVersion running) {
    Map.Entry<MinecraftVersion, T> entry = table.floorEntry(running);

    if (entry == null) {
        throw new IllegalStateException("no entry for " + running + ": a table starts at the oldest version");
    }

    return entry.getValue();
}
```

Never, since a patch release would have no entry:

```java
static <T> T valueAt(Map<MinecraftVersion, T> table, MinecraftVersion running) {
    return table.get(running);
}
```

## The life of the plugin

- **`onEnable` checks first, then starts.** Two checks: the installed PacketEvents is at least the version of the
  catalog, and PacketEvents supports the running server. A failed check logs one line that says what was found and
  what to install, and disables the plugin.
- **The steps start in order**: settings, engine, resolvers, service, listeners, commands, persisted screens. The
  model of [architecture.md](architecture.md) ("The wiring") shows them. Each step that starts something registers
  how to stop it.
- **A step that fails stops the enabling.** The steps already started are stopped in reverse order, the failure is
  logged once, and the plugin disables itself.
- **`onDisable` stops what was started, in reverse order**: it removes every screen from every viewer, unregisters
  the commands, the Bukkit listeners and the packet listener, unregisters the `ScreenService`, and stops every
  executor. Each stop runs in its own `try`: a stop that throws is logged and the next one still runs. It is one of
  the places where `RuntimeException` is caught ([java.md](java.md), "Where an exception ends").
- **An executor and the `HttpClient` are stopped with `shutdownNow()`, then a bounded wait**, never with `close()`
  nor a try-with-resources, P8 ([performance.md](performance.md)). The method is the model "Stopping an executor"
  of [java.md](java.md): every stop receives the same deadline, so that the whole stop waits `SHUTDOWN_WAIT` at
  most.
- **Every virtual thread comes from the one named executor**, never from `Thread.startVirtualThread` (P8).
- **The plugin class holds one field**, the started plugin, written by `onEnable` and by `onDisable` on a server
  thread. It is one of the six deviations of "What the platform imposes" in [java.md](java.md).
- **A screen created by another plugin is removed when that plugin is disabled.**
- **After `onDisable`, no thread of the plugin is alive and the server references no class of the plugin.**
  `ImageIO` does not look in the class loader of a plugin: `media` creates the reader of a shaded library (WebP)
  from the `ImageReaderSpi` it holds and never registers one in the registry of the JDK, which would keep a class
  of the plugin after disable. The rule is S5 ([security.md](security.md)); the image path is "The path of an
  image" of [performance.md](performance.md).

`onEnable` and `onDisable` are the two exceptions to P1 ([performance.md](performance.md)): the server runs them
once, outside the game loop. They may read the small files of the plugin (`config.yml`, `messages.yml`,
`screens.yml`) and wait for the executors within `SHUTDOWN_WAIT`. Everything else leaves the server thread:

- `/vd reload` reads the files on a virtual thread, builds the new records and swaps them (see "The settings");
- a change of `screens.yml` is written on a virtual thread (see "The persisted screens");
- restoring the screens at enable only registers them: their sources load like any other, off the server thread.

```java
/** The plugin class of Vision Display. */
public final class VisionDisplayPlugin extends JavaPlugin {
    private @Nullable StartedPlugin started;

    @Override
    public void onEnable() {
        try {
            started = StartedPlugin.start(this);
        } catch (RuntimeException failure) {
            getLogger().log(Level.SEVERE, "Vision Display could not start", failure);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        StartedPlugin current = started;
        started = null;

        if (current != null) {
            current.stop();
        }
    }
}
```

`StartedPlugin.stop()` runs the registered stops, the last started first. The step that stops an executor calls
the `stop` method of "Stopping an executor" in [java.md](java.md):

```java
void stop() {
    for (Runnable step : stops) {
        try {
            step.run();
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "A step of the stop failed", failure);
        }
    }
}
```

The `System.Logger` that `core`, `media` and the backends receive is `PluginSystemLogger`, an adapter in the root
package of `vision-display` that writes to the logger of the plugin. Its table of levels is in "Logging" of
[java.md](java.md). No code calls `System.getLogger`: its output does not name the plugin.

## The settings

- **One reader.** The package `settings` of `vision-display` turns each file into immutable records. `core` and
  `media` never see a file nor a key name (L15).
- **Read at enable and at `/vd reload`.** `/vd reload` is delivered by lot 5. No other moment reads a file of
  settings.
- **The whole file is validated before any value is used**: the type, the unit and the range of every key, with
  exact arithmetic. The shape of a limit is in "Limits" of [security.md](security.md). The reader never calls
  `getInt` nor `getLong` on a raw value: it reads the text and parses it, so a wrong type or an overflow is an
  error, never a `0`.
- **One message per faulty key**, which names the file, the key, what is allowed and what was found:
  `config.yml: <key> must be <what is allowed>, found "<value>"`. An unknown key gives a `WARNING` of the same
  shape.
- **At enable, an invalid key of `limits` or of `url` refuses the start**: every message is logged, then the plugin
  disables itself. The plugin never runs with a limit it could not read. Any other invalid key takes its default
  value, with its `WARNING`.
- **`/vd reload` reloads `config.yml` and `messages.yml` together.** The files are read and validated off the
  server thread, and the records are swapped at once, only when both files are valid. An invalid file is refused:
  the previous settings and messages stay, and the sender receives the messages above. The open screens do not
  move.
- **A setting that sizes a thread pool or the range of map ids applies at the next start.**
- **Code that must follow a reload receives a `Supplier` of the current record** and reads it at each use; code
  that cannot follow receives a value.
- **No default is written in this page.** The keys and the defaults that the design fixes are in the design
  document; the value of every other limit is decided at the sketch of the lot that delivers it.
  `docs/usage/configuration.md`, delivered by lot 5 with the `engine` section and completed by lot 8 with the
  `url` and `limits` sections, will list them for the administrator.

## The persisted screens

- **`screens.yml` is written off the server thread.** The thread that changes a screen copies the screens into an
  immutable snapshot; a virtual thread writes it to `screens.yml.tmp` in the same folder, forces it to disk, then
  moves it onto `screens.yml` with `ATOMIC_MOVE`. A crash or a full disk leaves the previous file whole.
- **One writer at a time.** At most one write waits, and a newer snapshot replaces the one that waits.
- **A `screens.yml` that cannot be read is never written over.** The plugin logs the error of the parser with its
  line, starts without persisted screens, and writes nothing to that file until a start reads it.
- **A screen whose world is not loaded is kept**, in memory and in the file. It shows nothing until
  `WorldLoadEvent` and stops again at `WorldUnloadEvent`. A save never drops a screen because its world is missing.
- **Each entry is validated like the command that created it**: its id, its size against the limits, its path
  through S8 and its URL through S1, S2 and S16 ([security.md](security.md)). An entry that fails is logged once
  with its id and written back untouched at the next save.
- **A failed save is logged once**, keeps the state in memory, and is tried again at the next change.
- **Per-player sources are never saved.**

## Commands and messages

- **Every text shown by a command lives in `messages.yml`**, never inline in the code. A message is a plain string
  with `&` colour codes: Spigot has no Adventure.
- **Colour codes are translated once, when `messages.yml` is loaded, on the template alone.** A value is inserted
  afterwards and is never translated: `§` and every control character are removed from it before the insertion.
- **The id of a screen has 1 to 32 characters among `[A-Za-z0-9_-]`**, compared without case with `Locale.ROOT` and
  displayed with the case that was typed. A command refuses any other id before it calls the API, which applies
  the same rule ([api.md](api.md)).
- **Every argument is parsed into a typed value** by a parser that returns a refusal, never an exception: a size
  (`<columns>x<rows>`), a duration, an id, a player name. A number is parsed with its bounds.
- **A subcommand that needs a player says so to any other sender.** No cast to `Player` without that check.
- **Tab completion never reads the disk.** File names come from a list refreshed off the server thread and capped
  by a constant.
- **A refusal caused by a command goes to its sender.** It is logged at `DEBUG`, never at `WARNING`: a sender could
  otherwise fill the console.
- **The command dispatcher is where the failures of a command end** ([java.md](java.md), "Where an exception
  ends"): Bukkit never receives an exception of the plugin.
- **A command answers through the reply object.** The plugin class builds it on `TaskScheduler` and hands it to the
  commands. It keeps the UUID of the sender, never the `CommandSender`, and sends the message on the thread of that
  sender when the future completes ([architecture.md](architecture.md), "The wiring").

Write:

```java
void refresh(CommandSender sender, Screen screen) {
    Reply reply = replies.to(sender);

    screen.refresh().whenComplete((ignored, failure) ->
            reply.send(failure == null ? messages.refreshed(screen.id()) : messages.refreshFailed(screen.id())));
}
```

Never:

```java
void refresh(CommandSender sender, Screen screen) {
    screen.refresh().join();
    sender.sendMessage("&aScreen refreshed");
}
```

## What holds these rules

| Rule | Held by |
|---|---|
| no call to a method newer than the oldest version | the compilation against the oldest Spigot and Paper APIs ([build.md](build.md)) |
| no deprecated method of a server API | `-Xlint:deprecation,removal` with `-Werror` ([build.md](build.md)) |
| no NMS, no CraftBukkit, no reflection, no Netty outside the transport class | `LayoutRules.SERVER_INTERNALS` ([architecture.md](architecture.md)) |
| no type of `net.kyori..` | `LayoutRules.NO_ADVENTURE` |
| no call to `PacketEvents.setAPI`, `load`, `init` nor `terminate` | `BukkitBackendArchitectureTest` |
| no type of `org.bukkit.scheduler..` outside `BukkitTaskScheduler`; no listener of `PlayerMoveEvent` | `BukkitBackendArchitectureTest` and `PluginArchitectureTest` |
| the service file of the Paper backend is in the plugin jar | `verifyPluginJar` ([build.md](build.md)) |
| the content of `plugin.yml` | review |
| a version table and its `floorEntry` | one unit test per table |
| the settings: an invalid value, an unknown key, a missing file, an overflowing number, a refused reload | unit tests of `vision-display` |
| the persisted screens | `keepsThePreviousFileWhenTheWriteFails`, `neverOverwritesAFileItCouldNotRead`, `keepsAScreenWhoseWorldIsNotLoaded` |
| the parsers of arguments and the insertion of values into messages | unit tests of `vision-display` |
| the packet listener builds no object and never throws | review |
| the start and the stop, step by step, also when a step fails | unit tests of the steps with fakes, and the branch reviewer ([workflow.md](workflow.md)) |
| what a running server alone shows | the in-game checks listed for the owner, on the oldest and on the newest version |

## To confirm

- The names of the PacketEvents methods used in this page and in the models: the silent write and the flush,
  `PacketListener.onPacketSend`, `PacketSendEvent.getPacketType`, `User.getUUID`, the accessor of the channel of a
  player, the accessor of the connection state, and the calls that give the version of PacketEvents and the version
  of the server. Lot 5, on the version of the catalog.
- The thread on which PacketEvents calls an outbound packet listener on each platform: lots 5 and 6.
- Whether a packet written with a silent method still goes through ViaVersion: in-game check at lot 5.
- Whether the jar of the PacketEvents plugin relocates Adventure: lot 5. The rule on `net.kyori` holds either way.
- What the client does with a bundle over 4,096 packets, and that bound on 26.x: in-game check at lot 5, with a
  16 × 9 screen that shows noise.
- Whether Bukkit calls `onDisable` when `onEnable` disables the plugin, and when `onEnable` throws: lot 5.
- What `ConfigurationSection.getInt` returns for a value of the wrong type or out of range: lot 5. The reader never
  relies on it.
- Where `ImageIO` looks for its reader providers, and what `IIORegistry` keeps after a registration: lot 4, on a
  server.
- The Netty version of the oldest server of the range: lot 5.
