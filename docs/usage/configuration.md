# Configuration

Vision Display reads `config.yml`, `messages.yml` and `screens.yml` from `plugins/VisionDisplay/`. Every numeric limit
is strictly positive with its unit and bounded by a hard ceiling; `0`, negative numbers, empty values and words such as
`unlimited` are refused.

## Requirements

- Vision Display installed so default `config.yml` and `messages.yml` exist in `plugins/VisionDisplay/` (see
  [installation.md](installation.md)).

## Changing settings

1. Open `plugins/VisionDisplay/config.yml` in a text editor.
2. Adjust values under `engine`, `limits` or `url` within the allowed ranges of the reference tables below.
3. Run `/vd reload` to apply updated messages and settings that take effect immediately (`engine.view-distance` and
   `engine.update-distance` for newly created or subsequently restored screens, and all `url` settings except
   `url.connect-timeout`). Restart the server to apply settings that size thread pools, bandwidth budgets, map
   identifier ranges, HTTP client connect timeout or global limits (`engine.max-fps`, `engine.broadcast-threads`,
   `engine.media-threads`, `engine.bandwidth-per-viewer`, `engine.bandwidth-total`, `engine.map-id-start`,
   `limits.max-screen-size`, `limits.max-screens`, `limits.max-image-pixels`, `limits.max-local-file-bytes`,
   `limits.max-gif-frames`, `limits.max-animation-memory`, `limits.max-total-memory`, `url.connect-timeout`).

At server startup, an invalid key under `limits` or `url` stops the plugin from enabling. An invalid key under `engine`
logs a warning and falls back to its default. During `/vd reload`, any invalid key in either `config.yml` or
`messages.yml` refuses the reload and keeps the previous configuration active.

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
| `engine.view-distance` | Integer (blocks) | `64` | `512` | Distance beyond which packet item frames are destroyed for a viewer (applies to newly created or restored screens on `/vd reload`). |
| `engine.update-distance` | Integer (blocks) | `48` | `view-distance` | Distance beyond which map updates pause while item frames remain spawned (applies to newly created or restored screens on `/vd reload`). |
| `engine.bandwidth-per-viewer` | Byte size (`B`, `KB`, `MB`, `GB`) | `2MB` | `16MB` | Uncompressed map bytes per second allowed for one viewer (applies on restart). |
| `engine.bandwidth-total` | Byte size (`B`, `KB`, `MB`, `GB`) | `32MB` | `256MB` | Uncompressed map bytes per second allowed across all viewers (applies on restart). |
| `engine.map-id-start` | Integer (`>= 0`) | `1000000` | `2147483647` | Starting virtual map identifier allocated to screens (applies on restart). |

### `config.yml`: `limits` section

| Key | Type | Default | Ceiling | Effect |
|---|---|---|---|---|
| `limits.max-screen-size` | `<columns>x<rows>` | `16x9` | `32x32` | Maximum width and height of a screen in maps (applies on restart). |
| `limits.max-screens` | Integer | `64` | `512` | Maximum number of concurrent screens (applies on restart). |
| `limits.max-image-pixels` | Integer | `16000000` | `67108864` | Maximum pixel count (`width * height`) of a source image before decoding (applies on restart). |
| `limits.max-local-file-bytes` | Byte size (`B`, `KB`, `MB`, `GB`) | `16MB` | `64MB` | Maximum size of a local image or GIF file read from `media/` (applies on restart). |
| `limits.max-gif-frames` | Integer | `600` | `3600` | Maximum number of frames decoded from one animated GIF (applies on restart). |
| `limits.max-animation-memory` | Byte size (`B`, `KB`, `MB`, `GB`) | `32MB` | `128MB` | Maximum delta byte size kept in memory for one decoded animated GIF (applies on restart). |
| `limits.max-total-memory` | Byte size (`B`, `KB`, `MB`, `GB`) | `256MB` | `1024MB` | Maximum memory budget for decoded frames, animations and canvases (applies on restart). |

### `config.yml`: `url` section

| Key | Type | Default | Ceiling | Effect |
|---|---|---|---|---|
| `url.max-download` | Byte size (`B`, `KB`, `MB`, `GB`) | `8MB` | `32MB` | Maximum HTTP response body size before the download is cancelled. |
| `url.connect-timeout` | Duration (`ms`, `s`, `m`, `h`) | `5s` | `30s` | Maximum time allowed to establish an HTTP connection (applies on restart). |
| `url.timeout` | Duration (`ms`, `s`, `m`, `h`) | `10s` | `60s` | Maximum total time across all redirect hops, headers and response body. |
| `url.max-redirects` | Integer | `3` | `10` | Maximum number of HTTP redirects followed manually. |
| `url.max-concurrent` | Integer | `8` | `32` | Maximum simultaneous HTTP downloads across all hosts. |
| `url.max-concurrent-per-host` | Integer | `2` | `8` | Maximum simultaneous HTTP downloads to a single host. |
| `url.min-refresh` | Duration (`ms`, `s`, `m`, `h`) | `5s` | `3600s` | Minimum periodic refresh interval; shorter intervals are clamped to this value. |
| `url.allowed-hosts` | List of exact host names | `[]` | None | When non-empty, restricts public URL downloads to these exact lower-case ASCII host names at every hop. |
| `url.allowed-internal-hosts` | List of exact host names | `[]` | None | Exact host names permitted to resolve to non-public IP addresses at every hop. |

Setting `url.allowed-hosts` to the exact domains serving screen images is recommended on public servers because it
protects against hostile DNS answers even if an allowed domain changes records. Entries are matched exactly after IDN
ASCII conversion, without wildcards, suffixes or ports.

Warning regarding `url.allowed-internal-hosts`: adding a host to `url.allowed-internal-hosts` lifts the private-address
filter for that exact host alone, allowing Vision Display to connect to loopback, LAN or cloud-internal services on
that host. Leave this list empty unless an internal image server is operated on purpose, and never add shared or
untrusted host names. A host listed in `url.allowed-internal-hosts` does not need to be repeated in `url.allowed-hosts`;
all other checks (HTTP/HTTPS scheme, no credentials, no HTTPS-to-HTTP downgrade, download size, timeout and image
decoding limits) remain enforced.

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
