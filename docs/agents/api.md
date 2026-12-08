# The public API

`api/` is what third-party plugins compile against. A plugin compiled against one version calls the signatures of
that version: a signature that changes afterwards breaks that plugin. This page gives the rules of the design of
the API, of the code of other plugins that it lets in, of its Javadoc and of its evolution.

## The surface

- The public API is the package `party.maigo.visiondisplay.api` and its sub-packages (`source`, `playback`,
  `palette`, `event`, `exception`). Nothing else is public.
- `api` holds interfaces, values (records, enums, `final` classes with their builders, static factories and the
  validation of their arguments), events and exceptions. It holds no engine logic: no code of `api` decodes,
  schedules, sends or keeps state. It depends on no other module.
- Its only compile dependencies are the Bukkit API, `compileOnly`, for `Plugin` and the events, and JSpecify and the
  JetBrains annotations ([architecture.md](architecture.md), "The dependencies").
- A signature never shows a type of `core`, `media`, a backend, PacketEvents, Netty, Adventure or the server
  internals. Adventure does not exist on Spigot.
- The one static method of `api` is `VisionDisplay.service()`. It reads the Bukkit `ServicesManager` and holds no
  state ([architecture.md](architecture.md), "Who implements the API").

## The types in a signature

- **Players and worlds are designated by `UUID`.** A `Player` object is bound to a region under Folia and becomes
  invalid at disconnection; the API neither stores nor returns one. `Plugin` is accepted as the owning plugin of a
  screen.
- **A value that is complete by nature is a record.** `ScreenGeometry` is one: a world, an origin, a facing and a
  size describe a wall entirely.
- **A type that may gain a setting or a measure is a `final` class.** `RenderOptions` and `ScreenSpec` have a
  private constructor, a builder, `equals`, `hashCode` and `toString`; `ScreenStats` has accessors. A new option
  or a new measure is then an addition, where a new record component would change the canonical constructor.
- **No record holds an array**, and no value of `api` is mutable.
- **Durations are `java.time.Duration`, paths are `java.nio.file.Path`**, never a `long` of milliseconds nor a
  `String` path.
- **A factory of a sealed type is named after its variant**: `ContentSource.image(...)`, `ContentSource.url(...)`.
- **Images enter as `BufferedImage` or as indexed bytes.** An array passed to the API is copied before the method
  returns, into a buffer the engine reuses; an array returned by the API is a copy.
- **A method whose caller awaits the result of an I/O returns a `CompletableFuture`**: `Screen.refresh()`. It never
  blocks a server thread, P1 ([performance.md](performance.md)), and never completes with `null`.
- **A method that starts a read returns at once**: `setSource` returns before the content is loaded, and a failure
  of the load fires `ScreenSourceErrorEvent`.
- **A boolean parameter is allowed for a setter of one property**: `Playback.setLooping(boolean)`.
- **`toString()` of `UrlTemplate` and of `UrlSource` never shows a query string**, S11 ([security.md](security.md)).

## Contracts every element states

1. **Nullness.** Every package is `@NullMarked`; a public method returns an `Optional` or an empty collection,
   never `null`.
2. **Thread safety.** Every method of the API may be called from any thread, and its Javadoc says so. A method
   that cannot be made thread-safe is not added to the API: the agent asks the owner.
3. **Failure.** A misuse throws at once (`IllegalArgumentException`, `IllegalStateException`,
   `NullPointerException`). A failure at run time (network, decoding) fires `ScreenSourceErrorEvent` and, when the
   method returned a future, completes it exceptionally with a `VisionDisplayException`.
4. **Ownership.** A screen belongs to the `Plugin` that created it, its owning plugin, and is removed when that
   plugin is disabled.
5. **The id of a screen.** An id has 1 to 32 characters among `[A-Za-z0-9_-]`. Two ids are compared without their
   case, with `Locale.ROOT`: `Lobby` and `lobby` name one screen. An id is displayed with the case its creator
   typed. The API refuses any other id with `IllegalArgumentException`; the commands apply the same rule
   ("Commands and messages" of [platforms.md](platforms.md)).
6. **The life of a per-player source.** The engine never removes a per-player source by itself: it stays until
   `clearSource(player)` or the removal of the screen, across a disconnection. The Javadoc of
   `setSource(UUID, ContentSource)` says that the caller owns this lifetime. An offline player costs one table
   entry and no decoding ([architecture.md](architecture.md), "The life of a viewer").
7. **A frame sink.** `FrameSink.submit` and `submitIndexed` keep the latest frame only: a frame submitted while the
   previous one waits replaces it, and no frame queues, P4 ([performance.md](performance.md)). An array of the
   wrong length throws `IllegalArgumentException`, and so does an index outside the palette. A sink whose screen
   was removed ignores what it receives.
8. **Before enable and after disable.** `VisionDisplay.service()` throws `IllegalStateException` with the message
   `Vision Display is not enabled`.

## Who implements what

- The interfaces that Vision Display alone implements (`ScreenService`, `Screen`, `Playback`, `FrameSink`,
  `MapPalette`) are annotated with `@ApiStatus.NonExtendable`: a method added to one of them breaks no plugin. The
  module that implements each one is in "Who implements the API" of [architecture.md](architecture.md).
- A plugin implements one extension point: the producer given to `ContentSource.custom(...)`. It is a named
  functional interface of `api`, `FrameProducer`, never `java.util.function.Consumer`: its Javadoc states the
  thread that calls it and what a thrown exception does. An abstract method added to it breaks every plugin.
- `ContentSource` is sealed: a plugin adds a kind of content through `CustomSource`, never by implementing the
  interface.

```java
/**
 * Produces the frames of a custom source.
 *
 * <p>Vision Display calls this producer on a virtual thread, never on a server thread: the method may block. An
 * exception it throws ends the source and fires a
 * {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent}.
 *
 * @since 0.1.0
 */
@FunctionalInterface
public interface FrameProducer {
    /**
     * Submits frames to a sink for as long as the source lives.
     *
     * @param sink the sink that receives the frames; it may be used from any thread
     */
    void produce(FrameSink sink);
}
```

## Code of other plugins

A listener of an event, a continuation on a returned future and a `FrameProducer` are code that the project does
not control: it may block, throw, or call the API again. It never runs on the clock thread, on a thread of the
broadcast pool, of the video pool or of the media pool: P6 ([performance.md](performance.md)), and "The threads" of
[architecture.md](architecture.md).

- **An event that can be cancelled** (`ScreenCreateEvent`, `ScreenSourceChangeEvent`) is fired on the thread of the
  caller of the API, before any state changes, with no lock held.
- **An event that cannot be cancelled** (`ScreenRemoveEvent`, `ScreenViewerEnterEvent`, `ScreenViewerLeaveEvent`,
  `ScreenSourceErrorEvent`, `PlaybackEndEvent`) is handed to the events thread, `VisionDisplay-events`: one thread
  fed by a bounded queue, which fires the events in order. A slow listener delays events, never frames.
- **When the queue is full, the oldest event is dropped.** The drops are counted, and one `WARNING` is logged at
  each change of state (the drops start, the drops stop), never one per event. The size of the queue is the
  constant `EVENT_QUEUE` ("Constants to tune" of [performance.md](performance.md)).
- **No event is built without a listener.** The firing code tests the handler list first.
- **No event is fired while a lock of the engine is held.**
- **A future returned by the API is a copy**, completed on the virtual-thread executor: a caller that cancels or
  completes it changes nothing for the engine nor for another caller, and a continuation written by a plugin never
  runs on an engine thread. Its Javadoc says which thread completes it.
- **A future fails with the `VisionDisplayException` itself.** Inside the engine, the last stage unwraps a
  `CompletionException` before it completes the future of the API.
- **No stage is chained without its executor**: `thenApplyAsync(step, executor)`, never `thenApplyAsync(step)` nor
  `supplyAsync(task)`, which run on the common pool, P7 ([performance.md](performance.md)).
- **A `FrameProducer` is called on a virtual thread.** What it throws is a failure of its source.
- **A call into the code of another plugin is wrapped in `catch (Exception failure)`**: the failure becomes a
  `ScreenSourceErrorEvent` or one log line, and the engine goes on. It is the one kind of place where `Exception`
  is caught; every other place of "Where an exception ends" in [java.md](java.md) catches `RuntimeException`.

Write:

```java
void viewerEntered(String screenId, UUID viewer) {
    if (ScreenViewerEnterEvent.getHandlerList().getRegisteredListeners().length == 0) {
        return;
    }

    dispatcher.offer(new ScreenViewerEnterEvent(true, screenId, viewer));
}

CompletableFuture<Void> refresh() {
    return group.reload().thenApplyAsync(Function.identity(), callbacks);
}
```

Never:

```java
void viewerEntered(String screenId, UUID viewer) {
    pluginManager.callEvent(new ScreenViewerEnterEvent(true, screenId, viewer));
}

CompletableFuture<Void> refresh() {
    return group.reload();
}
```

## Events

- An event extends the Bukkit `Event`. Bukkit requires three members that the naming rules of
  [java.md](java.md) would refuse: a `private static final HandlerList`, the method `getHandlers()` and the static
  method `getHandlerList()`.
- The constructor takes the `async` flag as its first parameter and never calls `Bukkit`, so that a unit test
  builds an event without a server. `backends/bukkit` alone builds events: it passes `true` on the events thread,
  and `!Bukkit.isPrimaryThread()` for an event fired on the thread of a caller. The constructor is public and
  annotated with `@ApiStatus.Internal`.
- The Javadoc of every event says: "A listener may run on any thread. On Folia a synchronous call runs on the
  thread of some region, which may not own the player or the screen: a listener reads a player through the
  scheduler of that player."
- An event holds immutable data and identifiers (`UUID`, screen id), never a live engine object.
- An event is `Cancellable` only when cancelling has one meaning, written in its Javadoc.

```java
/**
 * Fired when the content of a screen could not be loaded or decoded.
 *
 * <p>A listener may run on any thread. On Folia a synchronous call runs on the thread of some region, which may
 * not own the player or the screen: a listener reads a player through the scheduler of that player.
 *
 * @since 0.1.0
 */
public final class ScreenSourceErrorEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String screenId;
    private final VisionDisplayException failure;

    /**
     * Creates the event. Vision Display alone calls this constructor.
     *
     * @param async whether the thread that fires the event is not a server thread
     * @param screenId the id of the screen
     * @param failure what went wrong
     */
    @ApiStatus.Internal
    public ScreenSourceErrorEvent(boolean async, String screenId, VisionDisplayException failure) {
        super(async);
        this.screenId = screenId;
        this.failure = failure;
    }

    /**
     * Returns the id of the screen whose content failed.
     *
     * @return the id of the screen
     */
    public String screenId() {
        return screenId;
    }

    /**
     * Returns what went wrong.
     *
     * @return the failure
     */
    public VisionDisplayException failure() {
        return failure;
    }

    /**
     * Returns the handlers of this event, as Bukkit requires.
     *
     * @return the handler list
     */
    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    /**
     * Returns the handlers of this event type, as Bukkit requires.
     *
     * @return the handler list
     */
    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
```

## Javadoc

Checked by `-Xdoclint:all -Werror`: a missing or broken Javadoc fails the build.

- Every public and protected element is documented: types, methods, constructors, record components
  (`@param` on the record), enum constants.
- The first sentence is a summary in the third person, ending with a period.
- `@param`, `@return` and `@throws` are present for every parameter, non-void return and exception a caller can
  trigger, `NullPointerException` included.
- `@since` gives the version that introduced the element: `0.1.0` until the first release.
- The thread-safety and the failure contract are stated.
- Every enum and every sealed type says whether it may gain a value in a minor version (see "Evolution").
- An example is a `{@snippet class="..." region="..."}` block. Its code lives in `api/src/snippets/java` and is
  compiled with the project, so an example always compiles against the current API; the recipe is in "The Javadoc,
  the snippets and japicmp of `api`" of [build.md](build.md).
- Each package has a `package-info.java` with a paragraph on its subject; `overview.html` shows a first screen in
  ten lines.
- A Javadoc describes the behaviour a caller relies on, never the implementation.

```java
/**
 * Replaces the content shown to one player on this screen.
 *
 * <p>The other players keep seeing the global source. The per-player source stays until
 * {@link #clearSource(UUID)} or the removal of this screen, even while the player is offline: the caller owns
 * its lifetime. This method may be called from any thread and returns before the content is loaded; a loading
 * failure fires a {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent}.
 *
 * @param player the unique id of the player
 * @param source the content to show to that player
 * @throws NullPointerException if {@code player} or {@code source} is null
 * @throws IllegalStateException if this screen was removed
 * @since 0.1.0
 */
void setSource(UUID player, ContentSource source);
```

## Evolution

- The API follows semantic versioning. The first release is 0.1.0. While the major version is 0, a minor version
  may break the API; the break is committed with `!` after its type.
- Version 1.0.0 is the decision of the owner alone: it is released when everything works and the owner has
  approved everything. No agent proposes it nor prepares it.
- From 1.0.0 on, a minor version adds, and only a major version removes or changes.
- `./gradlew :api:japicmp` compares the API with the previous release, on binary and on source compatibility, in
  both periods: a break is always seen, and a wanted one is committed with `!`. The task is skipped until a first
  release exists. Its baseline version, its `onlyIf` and its exclusions are wired in the same section of
  [build.md](build.md).
- An element still under design is annotated with `@ApiStatus.Experimental` and says so in its Javadoc; it may
  change in a minor version, and japicmp leaves it out.
- A removal is announced first: `@Deprecated(since = "x.y", forRemoval = true)` and a `@deprecated` Javadoc tag that
  names the replacement, for at least one minor version.

What is an addition and what is a break depends on the kind of type:

| Kind of type | An addition | A break |
|---|---|---|
| interface annotated with `@ApiStatus.NonExtendable` | a method | a method removed or changed |
| extension point (`FrameProducer`) | a `default` method | an abstract method added, a method changed |
| `final` class with a builder or accessors (`RenderOptions`, `ScreenSpec`, `ScreenStats`) | an option with its default, an accessor | an option or an accessor removed, a default changed |
| record (`ScreenGeometry`) | a method | a component added, removed, renamed or reordered |
| enum, sealed type whose Javadoc says it may grow | a constant, a permitted subtype | a constant or a subtype removed |
| enum, sealed type whose Javadoc says it is closed | no value | a constant or a permitted subtype added or removed |
| event | an accessor | a `Cancellable` added or removed, an accessor removed |
| exception | a subclass of `VisionDisplayException` | a parent changed |

- A public record never gains a component: its canonical constructor and its deconstruction pattern are part of
  the API.
- A constant added to an enum, or a subtype added to a sealed type, breaks every exhaustive `switch` of a
  third-party plugin. The Javadoc of each enum and of each sealed type of `api` therefore states, from its first
  version, one of the two: "This type may gain values in a minor version: a `switch` over it needs a `default`
  branch", or that it is closed.
- japicmp does not see these two cases: the reviewer of a change of `api` checks them.

## Before an addition to the API

A public element is added when a command of `vision-display/` or a third-party plugin cannot do its work without
it: the commands reach the engine through `api` alone. The spec proposes each new public element with its Javadoc;
the owner decides.

## What holds these rules

| Rule | Held by |
|---|---|
| `api` depends on itself, the JDK, Bukkit and the annotations only | `API_IS_SELF_CONTAINED` in `ApiArchitectureTest` |
| no class of `api` but `VisionDisplay` depends on `org.bukkit.Bukkit` | `ApiArchitectureTest` |
| every public and protected element has its Javadoc | `./gradlew :api:javadoc`, with `-Xdoclint:all -Werror` |
| an example compiles | the compilation of `api/src/snippets/java` ([build.md](build.md)) |
| nullness | NullAway |
| no array in a record | Error Prone `ArrayRecordComponent` |
| binary and source compatibility with the previous release | `./gradlew :api:japicmp` |
| growth of an enum or of a sealed type, components of a record, options as `final` classes | review |
| the id of a screen, the contract of `FrameSink`, the copy of a future | unit tests of the module that implements them |
| the events thread: bounded queue, drop of the oldest, count, one `WARNING` per change of state | unit tests of `backends/bukkit` |
| no event built without a listener, no lock held, no stage without its executor | review |
| thread safety and failure stated in every Javadoc | review |

## To confirm

- That Bukkit requires `getHandlers()` and the static `getHandlerList()` under these exact names on the Spigot API
  of the oldest version of the range: lot 2, on the Javadoc of that version.
- That `Bukkit.isPrimaryThread()` answers `true` on every region thread of Folia: in-game check at lot 6.
- What the client shows for an index outside the palette: in-game check at lot 7. The API refuses such an index
  whatever the answer.
- The cost of the pass that checks the indices of `submitIndexed`: `IndexCheckBenchmark` at lot 7, with its numbers
  in "Measured" of [performance.md](performance.md).
- The names of the japicmp properties for the source compatibility and for the excluded annotations, on the
  version of the plugin in the catalog: lot 2.
- When and how many times a `FrameProducer` is called for one `CustomSource`, and what ends it: the spec of lot 7
  fixes it, and the Javadoc of `FrameProducer` then says it.
