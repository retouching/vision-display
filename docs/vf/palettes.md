# Map Palettes and Hash Computation

Every `.vf` file carries an 8-byte `palette_hash` in its header at offsets `8` through `15`. This page defines the
palette colour table for Minecraft 1.21 through 26.x, the expansion formula from base colours to palette indices, and
the exact hash computation.

## Palette structure

Minecraft maps represent each pixel as an unsigned 8-bit index. Indices are grouped into sets of 4 shades per base
colour:

- Indices `0`, `1`, `2`, `3` (base `00`) are transparent. Their expanded RGB values are `(0, 0, 0)` with alpha `0`.
- Indices `4` through `4 * N - 1` (bases `01` through `N - 1`) are opaque colours with alpha `255`.
- For base `b >= 1` and shade `s` in `{0, 1, 2, 3}`, the palette index is `b * 4 + s`.

The 4 shade multipliers are:

| Shade `s` | Multiplier `m[s]` |
|---|---|
| 0 | `180` |
| 1 | `220` |
| 2 | `255` |
| 3 | `135` |

Each colour channel of index `b * 4 + s` (`b >= 1`) is computed with integer division (truncating toward zero):

```text
r = (base_r * m[s]) / 255
g = (base_g * m[s]) / 255
b = (base_b * m[s]) / 255
```

## Hash computation

To compute `palette_hash` for a palette of `E = 4 * N` entries (indices `0` through `E - 1`):

1. Build a byte array of length `3 * E`.
2. For each index `i` from `0` to `E - 1` in ascending order, append the 3 unsigned bytes `(r, g, b)` of entry `i`.
   For transparent indices `0..3`, append `(0, 0, 0)`.
3. Compute the SHA-256 digest of the `3 * E` bytes.
4. Take the first 8 bytes of the digest in digest order (bytes `0` through `7`).

Those 8 bytes are written verbatim to offsets `8` through `15` of the `.vf` file header.

## Minecraft 1.21 through 26.x palette

The standard Minecraft 1.21 through 26.x map palette has `62` base entries (`248` indices: `0..3` transparent and
`4..247` opaque). The expanded RGB buffer is `744` bytes long.

- Expanded entries: `248` (`0` through `247`)
- Valid pixel indices: `0..247` (`248..255` are invalid)
- `palette_hash` (hex, bytes 0 through 7): `85ec4f59b376c5af`

| Base | Hex RGB | Base | Hex RGB | Base | Hex RGB | Base | Hex RGB |
|---|---|---|---|---|---|---|---|
| 00 | `000000` (transparent) | 16 | `B24CD8` | 32 | `4A80FF` | 48 | `4C3223` |
| 01 | `7FB238` | 17 | `6699D8` | 33 | `00D93A` | 49 | `4C522A` |
| 02 | `F7E9A3` | 18 | `E5E533` | 34 | `815631` | 50 | `8E3C2E` |
| 03 | `C7C7C7` | 19 | `7FCC19` | 35 | `700200` | 51 | `251610` |
| 04 | `FF0000` | 20 | `F27FA5` | 36 | `D1B1A1` | 52 | `BD3031` |
| 05 | `A0A0FF` | 21 | `4C4C4C` | 37 | `9F5224` | 53 | `943F61` |
| 06 | `A7A7A7` | 22 | `999999` | 38 | `95576C` | 54 | `5C191D` |
| 07 | `007C00` | 23 | `4C7F99` | 39 | `706C8A` | 55 | `167E86` |
| 08 | `FFFFFF` | 24 | `7F3FB2` | 40 | `BA8524` | 56 | `3A8E8C` |
| 09 | `A4A8B8` | 25 | `334CB2` | 41 | `677535` | 57 | `562C3E` |
| 10 | `976D4D` | 26 | `664C33` | 42 | `A04D4E` | 58 | `14B485` |
| 11 | `707070` | 27 | `667F33` | 43 | `392923` | 59 | `646464` |
| 12 | `4040FF` | 28 | `993333` | 44 | `876B62` | 60 | `D8AF93` |
| 13 | `8F7748` | 29 | `191919` | 45 | `575C5C` | 61 | `7FA796` |
| 14 | `FFFCF5` | 30 | `FAEE4D` | 46 | `7A4958` | | |
| 15 | `D87F33` | 31 | `5CDBD5` | 47 | `4C3E5C` | | |

## Rules for a writer

- A writer must compute `palette_hash` from the exact expanded RGB table of the target palette.
- A writer must never emit a pixel index greater than or equal to the palette size (`248` for Minecraft 1.21 through
  26.x).

## Rules for a reader

- A reader must compare the header `palette_hash` against the hash of the active palette and refuse mismatched files.
- A reader must refuse any decoded pixel byte whose unsigned value is outside `[0, palette_size)`.
