# Encoding videos

The Vision Display command-line tool (`vision-display-cli.jar`) converts local video files into the Vision Display
Format (`.vf`), inspects metadata, verifies file conformance and renders PNG previews in the Minecraft map palette.
Encoding runs outside the Minecraft server so video decoding and colour quantisation never compete with server ticks.

## Requirements

- Java 21 or newer on the machine running the encoder.
- `vision-display-cli.jar` from the Vision Display release.
- FFmpeg installed on `PATH`, or passed explicitly with `--ffmpeg <path>`, when running `encode`. The `info`, `verify`
  and `preview` commands do not require FFmpeg.
- A local video file in one of the permitted container formats: `mp4`, `mov`, `matroska`, `webm`, `avi`, `ogg`, `gif`,
  `image2` or `mpegts`.

## Encoding a video

1. Choose the target screen size in maps, for example `4x3` (512 by 384 pixels, at most 256 maps).
2. Run the encoder on a local video file:

```sh
java -jar vision-display-cli.jar encode intro.mp4 -o intro.vf --size 4x3 --fps 20 --fit fill --dither bayer
```

   The tool launches FFmpeg directly without a shell, reads raw frames in bounded memory, writes to `intro.vf.part`,
   prints periodic progress lines and moves `intro.vf.part` atomically to `intro.vf` once FFmpeg exits with status 0.
3. Verify the resulting file before copying it to `plugins/VisionDisplay/media/`:

```sh
java -jar vision-display-cli.jar verify intro.vf
```

   The tool prints `OK: intro.vf (<frames> frames, <blocks> blocks, 4x3 maps)` and exits with status 0.

### Reducing bitrate with lossy tile deltas

Passing `--lossy-delta <0..255>` (alias `--threshold`) skips updating any 16 by 16 pixel tile whose maximum per-channel
RGB difference from the previous frame stays within the threshold. A value of `0` is lossless. Values between `8` and
`20` suppress minor dithering flicker on static backgrounds while keeping encoder and decoder states identical.

## Inspecting and verifying a video

1. Run `info` to inspect the header metadata and average bitrate of a `.vf` file:

```sh
java -jar vision-display-cli.jar info intro.vf
```

   The tool prints the file size, dimensions in maps and pixels, frame rate, frame count, duration, keyframe block
   count, loop flag, palette hash and average bitrate.
2. Run `verify` to decompress and check every block, frame bitmask, checksum and palette index in bounded memory:

```sh
java -jar vision-display-cli.jar verify intro.vf
```

   The tool exits with status 0 when every check passes, or prints `Error: <reason>` to standard error and exits with
   status 1 when the file is truncated or corrupt.

## Previewing frames or images

1. Render a single frame of a `.vf` file to PNG using the exact Minecraft map palette:

```sh
java -jar vision-display-cli.jar preview intro.vf --frame 40 -o frame40.png
```

   The tool seeks to the nearest preceding keyframe, reconstructs frame 40 and writes `frame40.png`.
2. Render a range of frames to a directory:

```sh
java -jar vision-display-cli.jar preview intro.vf --from-frame 0 --to-frame 19 --out-dir frames
```

   The tool writes `frame-000000.png` through `frame-000019.png` inside `frames/`.
3. Preview how a still PNG, JPEG, GIF or WebP image looks after map palette quantisation and dithering:

```sh
java -jar vision-display-cli.jar preview banner.png -o banner-preview.png --size 4x3 --fit fill --dither blue_noise
```

   The tool writes `banner-preview.png` at the exact pixel dimensions of the target screen.

## Reference

### Commands

| Command | Arguments | Effect |
|---|---|---|
| `encode` | `<input> -o <output.vf> --size <cols>x<rows> [options]` | Encodes a local video file into `.vf` using FFmpeg. The output path may also be given as the second positional argument. |
| `info` | `<file.vf>` | Prints dimensions, frame rate, frame count, duration, block count, loop flag, palette hash, file size and average bitrate. |
| `verify` | `<file.vf>` | Validates header, index, every compressed block, checksum and pixel index in bounded memory. |
| `preview` | `<file.vf\|image> [options] (-o <out.png> \| --out-dir <dir>)` | Renders one `.vf` frame, a range of `.vf` frames, or a still image to PNG in map palette colours. |
| `help` | `[command]` | Prints command usage to standard output. |

### Encode options

| Option | Values | Default | Effect |
|---|---|---|---|
| `--size` | `<cols>x<rows>` (`1..255`, product at most `256`) | Required | Target screen size in maps (each map is 128 by 128 pixels). |
| `-o`, `--output` | `<path>` | Required | Destination `.vf` file path. |
| `--fps` | `1..20` | `20` | Target frame rate in frames per second. |
| `--fit` | `fit`, `fill`, `stretch` | `fit` | Scales uniformly with black bars (`fit`), scales uniformly and crops around the centre (`fill`), or stretches to fill (`stretch`). |
| `--dither` | `none`, `bayer`, `blue_noise`, `floyd_steinberg` | `bayer` | Dithering algorithm applied during map palette quantisation. Hyphenated aliases (`blue-noise`, `floyd-steinberg`) are accepted. |
| `--keyframe-interval` | positive integer, or `<n>s` with `--keyframe` | `5s` (`5 * fps`) | Maximum number of frames per compressed keyframe block. |
| `--lossy-delta` | `0..255` (alias `--threshold`) | `0` | Maximum per-channel RGB difference below which a 16 by 16 tile is kept unchanged from the previous frame. |
| `--loop` | flag | Off | Sets the loop-recommended flag in the `.vf` header. |
| `--ffmpeg` | `<path>` | Searched on `PATH` | Explicit path to the FFmpeg executable. |

### Preview options

| Option | Values | Default | Effect |
|---|---|---|---|
| `--frame` | non-negative integer | `0` | Zero-based frame index to render from a `.vf` file. |
| `--from-frame` | non-negative integer | `0` | First zero-based frame index of a range. |
| `--to-frame` | non-negative integer | Same as `--from-frame` | Last inclusive zero-based frame index of a range. |
| `-o`, `--output` | `<path>` | None | Destination PNG file for a single frame or image preview. |
| `--out-dir` | `<dir>` | None | Destination directory for a `.vf` frame range (`frame-000000.png`, ...). |
| `--size` | `<cols>x<rows>` | `4x3` | Target screen size in maps when previewing a still image. |
| `--fit` | `fit`, `fill`, `stretch` | `fit` | Scaling fit mode when previewing a still image. |
| `--dither` | `none`, `bayer`, `blue_noise`, `floyd_steinberg` | `bayer` | Dithering mode when previewing a still image. |

## Errors

| Message | Cause | Fix |
|---|---|---|
| `Error: FFmpeg not found on PATH; install FFmpeg (https://ffmpeg.org/download.html) or pass --ffmpeg <path>` | No executable `ffmpeg` binary was found on `PATH`. | Install FFmpeg and add it to `PATH`, or pass `--ffmpeg /path/to/ffmpeg`. |
| `Error: input refused: only local files are allowed` | The input argument starts with a protocol prefix such as `http://`, `https://`, `concat:` or `pipe:`. | Pass a local file path instead of a URL or FFmpeg protocol string. |
| `Error: input refused: local regular file not found (<path>)` | The input path does not exist or points to a directory. | Check the path and ensure it points to a readable local file. |
| `Error: ffmpeg exited with code <n>: <details>` | FFmpeg failed to decode the file, or the container format is outside the permitted list. | Inspect `<details>` and remux the source into a permitted format such as `mp4` or `matroska`. |
| `Error: ffmpeg output truncated in the middle of a frame: ...` | FFmpeg closed its output stream before completing a full RGB24 frame. | Check the source video for corruption and retry with a clean input file. |
| `Error: ffmpeg timed out waiting for frame data after ...` | FFmpeg stopped producing frames before the per-frame timeout elapsed. | Verify the source file is readable and not stalled on slow storage. |
| `Error: vf ...` | The `.vf` file failed header, index, checksum, window or palette validation. | Re-encode the video with `encode` or check the encoder against [conformance.md](../vf/conformance.md). |
