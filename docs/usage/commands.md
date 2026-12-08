# Commands

The `/visiondisplay` command (alias `/vd`) creates, removes, lists and configures screens, and reloads the plugin
files. A screen is a wall of maps in packet-only item frames; no real entities or map items are written to the world.

## Requirements

- Vision Display installed and enabled (see [installation.md](installation.md)).
- Operator status or the matching `visiondisplay.command.<subcommand>` permission.
- For `/vd create`, an in-game player looking at a solid block face within 10 blocks.

## Creating a screen and showing an image

1. Place a PNG, JPEG, GIF or WebP file inside `plugins/VisionDisplay/media/`, for example `banner.png`.
2. Stand in front of a flat wall in the game and look at the block face where the top-left map belongs.
3. Run `/vd create hall 4x3`.
   The plugin replies with the screen identifier, size, facing direction and origin block coordinates.
4. Run `/vd source hall image banner.png fit=fill dither=bayer`.
   The plugin loads and converts the image off the server thread and displays it on the screen.
5. Run `/vd list` to confirm the screen and its active source appear in the list.

## Setting a per-player image override

1. Place the player-specific image inside `plugins/VisionDisplay/media/`, for example `vip.png`.
2. Run `/vd player hall Steve set image vip.png fit=fill dither=bayer`.
   Steve receives `vip.png` on screen `hall` while other viewers keep seeing the global source.
3. Run `/vd player hall Steve clear` to remove the override and return Steve to the global source.
   Per-player overrides are runtime-only and are not saved to `screens.yml`.

## Reloading configuration and messages

1. Edit `plugins/VisionDisplay/config.yml` or `plugins/VisionDisplay/messages.yml`.
2. Run `/vd reload`.
   When both files pass validation, the plugin applies the new settings and messages and replies
   `Configuration and messages reloaded.` When either file contains an error, the plugin keeps the previous
   configuration and prints every faulty key. Open screens remain in place.

## Profiling a screen

1. Run `/vd profile hall 15s` (the duration argument is optional and defaults to `15s`, within `1s` to `60s`).
   The plugin replies immediately that profiling has started.
2. When the window ends, the plugin prints viewer counts, frame rate, dropped frames, video underruns, total and
   per-viewer bandwidth, median and p99 broadcast turn latency, thread CPU percentages, JVM heap usage, and a
   single-line summary.
   At most one profile runs at a time per screen.

## Reference

| Command | Permission | Sender | Effect |
|---|---|---|---|
| `/vd create <id> <columns>x<rows>` | `visiondisplay.command.create` | Player | Creates a screen on the targeted block face and saves it to `screens.yml`. |
| `/vd remove <id>` | `visiondisplay.command.remove` | Any | Removes the screen, destroys its packet item frames and deletes it from `screens.yml`. |
| `/vd list` | `visiondisplay.command.list` | Any | Lists all registered screens with their size, world and current source. |
| `/vd info <id>` | `visiondisplay.command.info` | Any | Shows the geometry, global source (with any URL query string omitted), viewer and group counts, runtime statistics and playback state of a screen. |
| `/vd source <id> image <file> [options]` | `visiondisplay.command.source` | Any | Sets a global still image or animated GIF source from `plugins/VisionDisplay/media/`. |
| `/vd source <id> url <url> [refresh=<dur>] [options]` | `visiondisplay.command.source` | Any | Sets a global remote URL image source with optional periodic refresh. |
| `/vd source <id> video <file> [loop=true\|false]` | `visiondisplay.command.source` | Any | Sets a global `.vf` video source from `plugins/VisionDisplay/media/`. |
| `/vd player <id> <player> set image <file> [options]` | `visiondisplay.command.player` | Any | Sets a runtime per-player image or animated GIF override (accepts an online player name or a UUID). |
| `/vd player <id> <player> set url <url> [refresh=<dur>] [options]` | `visiondisplay.command.player` | Any | Sets a runtime per-player URL override, expanding `{uuid}` and `{name}` placeholders. |
| `/vd player <id> <player> set video <file>` | `visiondisplay.command.player` | Any | Sets a runtime per-player `.vf` video override from `plugins/VisionDisplay/media/`. |
| `/vd player <id> <player> clear` | `visiondisplay.command.player` | Any | Clears the per-player override and returns the player to the global source. |
| `/vd refresh <id>` | `visiondisplay.command.refresh` | Any | Triggers an immediate asynchronous refresh of the screen's active sources. |
| `/vd play <id>` | `visiondisplay.command.play` | Any | Starts or resumes playback of the screen's global video or animated GIF. |
| `/vd pause <id>` | `visiondisplay.command.pause` | Any | Pauses playback of the screen's global video or animated GIF on the current frame. |
| `/vd seek <id> <time>` | `visiondisplay.command.seek` | Any | Seeks playback to `<time>` (such as `10s`, `1500ms` or `1:30`). |
| `/vd profile <id> [duration]` | `visiondisplay.command.profile` | Any | Measures throughput, turn latency, thread CPU and JVM heap for a screen over `duration` (`1s` to `60s`, default `15s`). |
| `/vd reload` | `visiondisplay.command.reload` | Any | Validates and reloads `config.yml` and `messages.yml` together. |

The permission `visiondisplay.admin` grants all subcommand permissions and defaults to operators.

### Screen identifiers and render options

- Screen identifiers contain 1 to 32 characters from `[A-Za-z0-9_-]`. Lookups ignore case; display keeps the original
  casing.
- Optional arguments for image and URL sources:
  - `refresh=<duration>` (URL sources only, default `0s` for no periodic refresh): duration with unit (`ms`, `s`, `m`,
    `h`); values shorter than `url.min-refresh` are clamped (see [sources.md](sources.md)).
  - `fit=fit|fill|stretch` (default `fit`): scales uniformly with transparent bands (`fit`), scales uniformly and
    crops around the centre (`fill`), or stretches to the exact dimensions (`stretch`).
  - `dither=none|bayer|blue_noise|floyd_steinberg` (default `bayer`): selects the dithering algorithm used during map
    palette quantisation.
  - `alpha=<0..255>` (default `128`): pixels with alpha below this threshold become transparent.

## Errors

| Message | Cause | Fix |
|---|---|---|
| `Permission <permission> required.` | The sender lacks the permission for the subcommand. | Grant the listed permission or `visiondisplay.admin`. |
| `This subcommand requires a player.` | `/vd create` was run from the console or a command block. | Run `/vd create` as an in-game player. |
| `Invalid screen id: must be 1 to 32 characters in [A-Za-z0-9_-].` | The identifier contains disallowed characters or exceeds 32 characters. | Choose an identifier using only ASCII letters, digits, `_` and `-`. |
| `Invalid size: expected <columns>x<rows> within <max>.` | The size syntax is wrong or exceeds `limits.max-screen-size`. | Use `<columns>x<rows>` within the configured limit. |
| `Look at a block face within 10 blocks to place a screen.` | No solid block face was hit within 10 blocks of the player. | Move closer to the wall and aim directly at a block face. |
| `File refused: <reason>` | The file path is missing, points outside `media/`, uses `..` or follows a symbolic link outside `media/`. | Place the file inside `plugins/VisionDisplay/media/` and pass a relative path. |
| `URL refused: <reason>` | The URL uses a disallowed scheme, includes credentials, places a variable in the host or is malformed. | Pass a valid `http` or `https` URL without credentials (see [sources.md](sources.md)). |
| `Refresh failed for screen <id>: <reason>` | Reloading the source failed because the file or remote URL could not be loaded or was refused. | Verify the source path or remote URL and check `config.yml` limits. |
| `Player <player> not found.` | The player name does not match an online player and is not a valid UUID. | Pass an online player's exact name or a UUID. |
| `Invalid time: <time>. Expected a non-negative duration such as 10s, 1500ms or 1:30.` | The seek time argument cannot be parsed as a duration or `mm:ss` timestamp. | Pass a non-negative duration (`ms`, `s`, `m`, `h`) or `mm:ss` timestamp. |
| `Command failed: profile duration must be between 1s and 60s` | The duration passed to `/vd profile` is invalid or outside `1s` to `60s`. | Pass a duration between `1s` and `60s`, or omit it to use `15s`. |
| `Command failed: a profile is already running for screen <id>` | Another `/vd profile` run is already active on that screen. | Wait for the current profile window to finish before starting another. |
| `Reload refused; previous configuration and messages kept:` | `config.yml` or `messages.yml` failed validation. | Correct each reported key and run `/vd reload` again. |
