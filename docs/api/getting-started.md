# Getting started with the API

This guide adds the Vision Display API dependency to a third-party plugin and creates a first screen with
`VisionDisplay`, `ScreenService`, `ScreenGeometry`, `ScreenSpec` and `ContentSource`.

## Dependency

Vision Display publishes its API artifact as `party.maigo.visiondisplay:vision-display-api`. Declare it as a
compile-only dependency so the plugin uses the classes provided by the installed Vision Display jar at run time.

Gradle (Kotlin DSL):

```kotlin
dependencies {
    compileOnly("party.maigo.visiondisplay:vision-display-api:0.1.0")
}
```

Maven:

```xml
<dependency>
    <groupId>party.maigo.visiondisplay</groupId>
    <artifactId>vision-display-api</artifactId>
    <version>0.1.0</version>
    <scope>provided</scope>
</dependency>
```

Declare Vision Display as a dependency in `plugin.yml` so the server enables Vision Display before the calling plugin:

```yaml
depend:
  - VisionDisplay
```

## Creating a first screen

```java
ScreenService service = VisionDisplay.service();
var geometry = new ScreenGeometry(worldId, 0, 64, 0, ScreenFacing.NORTH, 4, 3);
ScreenSpec spec = ScreenSpec.builder("lobby", geometry)
        .initialSource(ContentSource.image(Path.of("plugins/MyPlugin/banner.png")))
        .build();
Screen screen = service.create(plugin, spec);
```

- `VisionDisplay.service()` reads the Bukkit `ServicesManager` and holds no static state.
- `ScreenGeometry` takes the world `UUID`, the block coordinates of the top-left map, the facing direction and the size
  in maps (each map is 128 by 128 pixels).
- Screen identifiers contain 1 to 32 characters from `[A-Za-z0-9_-]`. Lookups via `ScreenService.screen(String)` ignore
  case; `Screen.id()` returns the original casing.
- `ScreenService.create` fires a cancellable `ScreenCreateEvent` on the calling thread before registering the screen.
- Loading and converting the initial source runs off the server thread. A loading failure fires
  `ScreenSourceErrorEvent`.
- See [threading.md](threading.md) for thread guarantees across Spigot, Paper, Leaf and Folia, and
  [sources.md](sources.md) for global, per-player and custom sources. The Javadoc holds the full contract of each type.

## Ownership and removal

A screen belongs to the `Plugin` passed to `ScreenService.create`.

- Calling `screen.remove()` removes the screen, destroys its packet item frames for every viewer and fires
  `ScreenRemoveEvent`.
- When the owning plugin disables, Vision Display removes every screen owned by that plugin automatically.
- Calling any mutating method on a removed `Screen` throws `IllegalStateException`.

## Errors

| Exception | Thrown when | What the calling plugin does |
|---|---|---|
| `IllegalStateException` | `VisionDisplay.service()` is called before Vision Display enables or after it disables. | Declare `depend: [VisionDisplay]` in `plugin.yml` and read the service during or after `onEnable`. |
| `IllegalStateException` | The maximum number of screens is reached, the owning plugin is disabled, or a listener cancels `ScreenCreateEvent`. | Handle creation refusal or remove unused screens before creating another. |
| `IllegalArgumentException` | The screen identifier is invalid or already registered, or the dimensions exceed `limits.max-screen-size`. | Validate screen identifiers and sizes before calling `ScreenService.create`. |
| `NullPointerException` | A required argument is `null`. | Pass non-null values to every API method. |
