# Conformance and Reference Files

A `.vf` encoder or reader conforms to version 1 of the Vision Display Format when it satisfies every rule in
[format.md](format.md) and [palettes.md](palettes.md), decodes every valid reference file to the exact expected pixel
arrays, and rejects every invalid reference file.

## What the format does not constrain

Colour conversion, scaling, dithering and lossy delta thresholding are choices of the encoder. Two encoders may produce
different palette-indexed frames for the same source video. A file is conformant if a compliant reader decodes it
without error and every pixel index is valid for the declared palette.

## Reference files

The repository distributes reference `.vf` files under `core/src/test/resources/vf/`.

### Valid reference files

| File | Dimensions | Rate | Frames | Blocks | Flags | Expected decoded frames |
|---|---|---|---|---|---|---|
| `valid-minimal.vf` | `1x1` | `20/1` | `1` | `1` | `0` | Frame 0: solid palette index `34` (white) across all 64 tiles |
| `valid-delta-multiblock.vf` | `2x1` | `20/1` | `4` | `2` | `1` (loop) | Frame 0 (key): solid index `4`; Frame 1 (delta): tile 0 set to index `18` (red), all other tiles index `4`; Frame 2 (key): solid index `12`; Frame 3 (delta): empty mask (identical to Frame 2) |

### Invalid reference files

A compliant reader must reject each file below with a format error before allocating unbounded memory.

| File | Violation |
|---|---|
| `invalid-bad-magic.vf` | Magic bytes are `58 44 46 00` instead of `56 44 46 00` |
| `invalid-oversized-maps.vf` | Header declares `17x16` (`272` maps, exceeding the `256`-map limit) |
| `invalid-zstd-window.vf` | Block zstd frame header declares a `16 MiB` window (exceeding the `8 MiB` limit) |
| `invalid-bad-checksum.vf` | Last byte of the zstd block payload is flipped, breaking the zstd content checksum |
| `invalid-truncated-header.vf` | File is truncated to `32` bytes (shorter than the 64-byte header) |

## Rules for an encoder

- An encoder must produce files that pass every check of [format.md](format.md) and [palettes.md](palettes.md).
- An encoder should verify its output against a compliant reader and against the valid reference cases before release,
  because a subtle mismatch in tile ordering or bitmask endianness corrupts playback across all readers.

## Rules for a reader

- A reader must decode every valid reference file to the exact frame contents listed above.
- A reader must reject every invalid reference file with a format error, never with an out-of-memory error, an
  unhandled buffer underflow or a hang.
