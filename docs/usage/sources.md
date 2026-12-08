# Sources

A screen displays one content source at a time: a local image, an animated GIF, a remote URL image, a `.vf` video, or a
per-player override. Every source is loaded, decoded and converted to the Minecraft map palette off the server thread so
game ticks remain unaffected.

## Requirements

- A screen created with `/vd create` (see [commands.md](commands.md)).
- The permission `visiondisplay.command.source` for global sources, `visiondisplay.command.player` for per-player
  overrides, `visiondisplay.command.refresh` for manual refreshes, and `visiondisplay.command.play`,
  `visiondisplay.command.pause` and `visiondisplay.command.seek` for playback controls.
- For local images, animated GIFs and `.vf` videos, files placed inside `plugins/VisionDisplay/media/`.

## Showing a local image or animated GIF

1. Copy a PNG, JPEG, GIF or WebP file into `plugins/VisionDisplay/media/`, for example `lobby/banner.png` or
   `lobby/spinner.gif`.
2. Run `/vd source hall image lobby/banner.png fit=fill dither=bayer`.
   The plugin validates that the relative path stays inside `media/`, reads the image type from its bytes, checks its
   dimensions against `limits.max-image-pixels`, converts the colours to the map palette and displays the frame.
   When a GIF contains multiple frames, the plugin decodes every frame up to `limits.max-gif-frames` and stores only
   changed 16 by 16 pixel tiles within `limits.max-animation-memory` and `limits.max-total-memory`.

## Showing a `.vf` video

1. Copy a `.vf` file encoded for the screen's exact map dimensions into `plugins/VisionDisplay/media/`, for example
   `intro.vf`.
2. Run `/vd source hall video intro.vf loop=true`.
   The plugin validates the file path inside `media/`, streams and decompresses blocks off the broadcast thread with a
   bounded read-ahead buffer, and plays the video on the screen.
3. Run `/vd pause hall`, `/vd seek hall 1:30` or `/vd play hall` to control playback.
   When a global video has no viewers, no frames are decoded; playback resumes from the preceding key frame when a viewer
   returns.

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
| Local image or GIF | `/vd source <id> image <file> [fit=...] [dither=...] [alpha=...]` | PNG, JPEG, GIF (still and animated), WebP | Yes |
| Remote URL | `/vd source <id> url <url> [refresh=<dur>] [fit=...] [dither=...] [alpha=...]` | PNG, JPEG, GIF (first frame), WebP | Yes |
| Local `.vf` video | `/vd source <id> video <file> [loop=true\|false]` | Vision Display Format (`.vf`, version 1) | Yes |
| Per-player override | `/vd player <id> <player> set <image\|url\|video> ...` | Same as global source | No |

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
| `File refused: <reason>` | The path is missing, absolute, uses `..` or follows a symbolic link outside `media/`. | Place the file inside `plugins/VisionDisplay/media/` and pass a relative path. |
| `URL refused: <reason>` | The URL uses a disallowed scheme, includes credentials, uses an invalid placeholder or targets a blocked host or address. | Use a valid `http` or `https` URL on an allowed public host, or configure `url.allowed-hosts` in `config.yml`. |
| `Refresh failed for screen <id>: <reason>` | The remote server returned an error status, timed out, exceeded `url.max-download` or failed security checks. | Check the remote host, response size and timeout settings in `config.yml`. |
