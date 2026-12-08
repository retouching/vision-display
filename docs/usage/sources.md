# Sources

A screen displays one content source at a time: a local image, a remote URL image, or a per-player override. Animated
GIF playback and `.vf` videos arrive in a later release. Every source is loaded and converted to the Minecraft map
palette off the server thread so game ticks remain unaffected.

## Requirements

- A screen created with `/vd create` (see [commands.md](commands.md)).
- The permission `visiondisplay.command.source` for global sources, `visiondisplay.command.player` for per-player
  overrides, and `visiondisplay.command.refresh` for manual refreshes.
- For local images, files placed inside `plugins/VisionDisplay/media/`.

## Showing a local image

1. Copy a PNG, JPEG, GIF or WebP file into `plugins/VisionDisplay/media/`, for example `lobby/banner.png`.
2. Run `/vd source hall image lobby/banner.png fit=fill dither=bayer`.
   The plugin validates that the relative path stays inside `media/`, reads the image type from its bytes, checks its
   dimensions against `limits.max-image-pixels`, converts the colours to the map palette and displays the frame.

## Showing a remote URL image

1. Run `/vd source hall url https://cdn.example.com/banner.png refresh=30s fit=fill dither=bayer`.
   The plugin fetches the URL over HTTP or HTTPS, validates every resolved IP address and redirect hop, decodes the
   image from its bytes and displays the frame.
2. Run `/vd refresh hall` to trigger an immediate conditional reload (`If-None-Match` and `If-Modified-Since`).
   When the remote server replies with `304 Not Modified` or identical bytes, the plugin sends no map packets and keeps
   the current frame.

Periodic refreshes pause automatically while a screen has no viewers and resume when a viewer enters view distance.
When a periodic refresh fails, the screen keeps its last valid frame and doubles the retry delay until the remote host
recovers. Query strings are saved in `screens.yml` for persistence but never appear in chat messages, logs or `/vd list`.

## Setting per-player content

1. Run `/vd player hall Steve set image vip.png fit=fill` to show a local image to one player.
2. Run `/vd player hall Steve set url https://cdn.example.com/avatar/{uuid}.png?name={name} refresh=60s` to show a
   URL template expanded for that player.
   Supported placeholders are `{uuid}` and `{name}`, restricted to the path and query components and strictly
   percent-encoded so substituted values cannot alter the host or climb path segments.
3. Run `/vd player hall Steve clear` to remove the override and return the player to the global source.

Per-player overrides exist in memory only and are never saved to `screens.yml`.

## Reference

| Source type | Command syntax | Supported formats | Persisted in `screens.yml` |
|---|---|---|---|
| Local image | `/vd source <id> image <file> [fit=...] [dither=...] [alpha=...]` | PNG, JPEG, GIF (first frame), WebP | Yes |
| Remote URL | `/vd source <id> url <url> [refresh=<dur>] [fit=...] [dither=...] [alpha=...]` | PNG, JPEG, GIF (first frame), WebP | Yes |
| Per-player override | `/vd player <id> <player> set <image\|url> ...` | Same as global source | No |

### URL protections

- Only `http` and `https` schemes are accepted; URLs with user information (`user:pass@`) are refused.
- Every resolved IP address is checked before every request and every redirect hop; loopback, private, link-local,
  carrier-grade NAT, cloud metadata and reserved ranges are refused unless the exact host appears in
  `url.allowed-internal-hosts` (see [configuration.md](configuration.md)).
- Redirects are followed manually up to `url.max-redirects` hops; redirects from `https` to `http` are refused.
- Downloads are bounded by `url.max-download` in bytes and `url.timeout` in time; compressed responses
  (`Content-Encoding` other than `identity`) are refused.
- Refresh intervals shorter than `url.min-refresh` are clamped to `url.min-refresh`.

## Errors

| Message | Cause | Fix |
|---|---|---|
| `Image file refused: <reason>` | The path is missing, absolute, uses `..` or follows a symbolic link outside `media/`. | Place the file inside `plugins/VisionDisplay/media/` and pass a relative path. |
| `URL refused: <reason>` | The URL uses a disallowed scheme, includes credentials, uses an invalid placeholder or targets a blocked host or address. | Use a valid `http` or `https` URL on an allowed public host, or configure `url.allowed-hosts` in `config.yml`. |
| `Refresh failed for screen <id>: <reason>` | The remote server returned an error status, timed out, exceeded `url.max-download` or failed security checks. | Check the remote host, response size and timeout settings in `config.yml`. |
