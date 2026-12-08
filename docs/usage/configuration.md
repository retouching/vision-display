# Configuration

Vision Display reads `config.yml`, `messages.yml` and `screens.yml` from `plugins/VisionDisplay/`. Every numeric limit
is strictly positive with its unit and bounded by a hard ceiling; `0`, negative numbers, empty values and words such as
`unlimited` are refused.

## Requirements

- Vision Display installed so default `config.yml` and `messages.yml` exist in `plugins/VisionDisplay/` (see
  [installation.md](installation.md)).

## Changing settings

1. Open `plugins/VisionDisplay/config.yml` in a text editor.
2. Adjust values under `engine` or `limits` within the allowed ranges of the reference table below.
3. Run `/vd reload` to apply updated messages and settings that take effect immediately (`engine.view-distance`,
   `engine.update-distance` and `limits.max-screen-size` for newly created or restored screens). Restart the server to
   apply settings that size thread pools, bandwidth budgets, map identifier ranges or global limits (`engine.max-fps`,
   `engine.broadcast-threads`, `engine.media-threads`, `engine.bandwidth-per-viewer`, `engine.bandwidth-total`,
   `engine.map-id-start`, `limits.max-screens`, `limits.max-image-pixels`, `limits.max-local-file-bytes`,
   `limits.max-total-memory`).

At server startup, an invalid key under `limits` stops the plugin from enabling. An invalid key under `engine` logs a
warning and falls back to its default. During `/vd reload`, any invalid key in either `config.yml` or `messages.yml`
refuses the reload and keeps the previous configuration active.

## Customising messages

1. Open `plugins/VisionDisplay/messages.yml`.
2. Edit any template string using `&` colour codes (for example `&a`, `&c`, `&7`). Colour codes are translated once on
   the template when loaded; placeholder values are never translated.
3. Run `/vd reload` to validate and apply the changes.

## Reference

### `config.yml`: `engine` section

| Key | Type | Default | Ceiling | Effect |
|---|---|---|---|---|
| `engine.max-fps` | Integer | `20` | `20` | Maximum broadcast frame rate per content group (applies on restart). |
| `engine.broadcast-threads` | Integer | `2` | `8` | Number of platform threads in the broadcast pool (applies on restart). |
| `engine.media-threads` | Integer | `2` | `8` | Number of platform threads in the media decoding pool (applies on restart). |
| `engine.view-distance` | Integer (blocks) | `64` | `512` | Distance beyond which packet item frames are destroyed for a viewer. |
| `engine.update-distance` | Integer (blocks) | `48` | `view-distance` | Distance beyond which map updates pause while item frames remain spawned. |
| `engine.bandwidth-per-viewer` | Byte size (`B`, `KB`, `MB`, `GB`) | `2MB` | `16MB` | Uncompressed map bytes per second allowed for one viewer (applies on restart). |
| `engine.bandwidth-total` | Byte size (`B`, `KB`, `MB`, `GB`) | `32MB` | `256MB` | Uncompressed map bytes per second allowed across all viewers (applies on restart). |
| `engine.map-id-start` | Integer (`>= 0`) | `1000000` | `2147483647` | Starting virtual map identifier allocated to screens (applies on restart). |

### `config.yml`: `limits` section

| Key | Type | Default | Ceiling | Effect |
|---|---|---|---|---|
| `limits.max-screen-size` | `<columns>x<rows>` | `16x9` | `32x32` | Maximum width and height of a screen in maps. |
| `limits.max-screens` | Integer | `64` | `512` | Maximum number of concurrent screens (applies on restart). |
| `limits.max-image-pixels` | Integer | `16000000` | `67108864` | Maximum pixel count (`width * height`) of a source image before decoding (applies on restart). |
| `limits.max-local-file-bytes` | Byte size (`B`, `KB`, `MB`, `GB`) | `16MB` | `64MB` | Maximum size of a local image file read from `media/` (applies on restart). |
| `limits.max-total-memory` | Byte size (`B`, `KB`, `MB`, `GB`) | `256MB` | `1024MB` | Maximum memory budget for decoded frames and canvases (applies on restart). |

### `screens.yml`

Screens created with `/vd create` are saved atomically to `plugins/VisionDisplay/screens.yml` off the server thread.
Per-player overrides are never saved. A screen whose world is not loaded at startup remains in `screens.yml` and
activates automatically when that world loads. An unreadable `screens.yml` is never overwritten; invalid individual
entries are logged once and preserved untouched on the next save.

## Errors

| Message | Cause | Fix |
|---|---|---|
| `config.yml: <key> must be <range>, found "<value>"` | The value is `0`, negative, `unlimited`, missing a unit, overflowing or above the ceiling. | Set `<key>` to a valid positive value within the documented range. |
| `config.yml: unknown key "<key>"` | An unrecognised key appears in `config.yml`. | Check the spelling against the reference tables and remove obsolete keys. |
| `Could not read screens.yml; starting without persisted screens and leaving the file untouched` | `screens.yml` contains invalid YAML syntax. | Fix the YAML syntax in `screens.yml` and restart the server. |
