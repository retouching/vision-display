# Installation

Vision Display installs as a single plugin jar alongside PacketEvents and displays packet-only map screens without any
client modification. After installation, the server runs with default configuration files and an empty `media/` folder.

## Requirements

- Server platform: Spigot, Paper, Leaf or Folia.
- Minecraft version: 1.21 to 26.x (any release supported by the installed PacketEvents plugin).
- Java runtime: Java 21 or newer.
- Required dependency plugin: PacketEvents `2.14.0` or newer.

In-game verification on Spigot, Paper, Leaf and Folia across Minecraft 1.21 and 26.x has not yet been recorded.

## Installing the plugin

1. Download the PacketEvents plugin jar (`2.14.0` or newer) and place it in the `plugins/` folder of the server.
2. Download `VisionDisplay-<version>.jar` and place it in the `plugins/` folder of the server.
3. Start the server.
4. Confirm in the server console that `Vision Display enabled` appears and that the folder `plugins/VisionDisplay/`
   contains `config.yml`, `messages.yml` and `media/`.

## Placing local images

1. Copy a PNG, JPEG, GIF or WebP image into `plugins/VisionDisplay/media/`.
2. Reference the file by its path relative to `media/` when running `/vd source` (see [commands.md](commands.md)).

## Reference

| Item | Location | Purpose |
|---|---|---|
| Plugin jar | `plugins/VisionDisplay-<version>.jar` | Vision Display server plugin |
| Configuration | `plugins/VisionDisplay/config.yml` | Engine settings and safety limits |
| Messages | `plugins/VisionDisplay/messages.yml` | Command output templates |
| Persisted screens | `plugins/VisionDisplay/screens.yml` | Screens created with `/vd create` |
| Local media | `plugins/VisionDisplay/media/` | Directory read by `/vd source <id> image` |

## Errors

| Message | Cause | Fix |
|---|---|---|
| `PacketEvents 2.14.0 or newer is required, found <version>` | The installed PacketEvents jar is older than `2.14.0`. | Replace PacketEvents with version `2.14.0` or newer and restart the server. |
| `PacketEvents <version> does not support server version <server>` | The running Minecraft server version is newer than what the installed PacketEvents supports. | Update PacketEvents to a release that supports the server version and restart. |
| `Invalid config.yml limits: <detail>` | A key under `limits` in `config.yml` is invalid or above its ceiling. | Fix the reported key in `config.yml` (see [configuration.md](configuration.md)) and restart the server. |
