# Vision Display Format (`.vf`)

The Vision Display Format (`.vf`) stores pre-quantised, palette-indexed video frames divided into 16 by 16 pixel tiles
and grouped into zstd-compressed blocks. A file consists of three contiguous sections: a 64-byte header, a sequence of
compressed blocks, and a trailing block index.

## Conventions

- Every multi-byte integer is unsigned and stored in little-endian byte order, except the 8-byte palette hash, which is
  stored in raw SHA-256 digest byte order (bytes 0 through 7).
- A map is 128 by 128 pixels and holds 64 tiles of 16 by 16 pixels (256 bytes per tile).
- A screen of `columns` by `rows` maps contains `M = columns * rows` maps and `T = M * 64` tiles.
- Map index: `map = row * columns + column`, where `0 <= column < columns` and `0 <= row < rows`.
- Tile index: `tile = map * 64 + ty * 8 + tx`, where `0 <= tx < 8` and `0 <= ty < 8`.
- Within a tile, pixels are stored row by row: `offset = py * 16 + px`, where `0 <= px < 16` and `0 <= py < 16`.
- Each pixel is one unsigned byte representing an index into the map palette described in [palettes.md](palettes.md).
- Frame `i` (zero-based) displays at timestamp `i * fps_denominator / fps_numerator` seconds from the start of the
  video.

## Format limits

The format fixes three hard limits that are independent of any runtime configuration. A file that exceeds any limit is
invalid.

| Limit | Value |
|---|---|
| Maximum maps (`columns * rows`) | `256` |
| Maximum decompressed block size | `67,108,864` bytes (64 MiB) |
| Maximum zstd frame window size | `8,388,608` bytes (8 MiB) |

## File header (64 bytes)

The header occupies offsets `0` through `63` at the start of the file.

| Offset | Size | Type | Name | Meaning |
|---|---|---|---|---|
| 0 | 4 | bytes | `magic` | Fixed bytes `56 44 46 00` (`VDF\0`) |
| 4 | 2 | u16 | `version` | Format version; `1` for this specification |
| 6 | 2 | u16 | `flags` | Bit 0: `1` if looping is recommended, `0` otherwise. Bits 1 through 15: reserved (`0`) |
| 8 | 8 | bytes | `palette_hash` | First 8 bytes of the SHA-256 digest of the expanded RGB palette table ([palettes.md](palettes.md)) |
| 16 | 1 | u8 | `columns` | Screen width in maps (`1..255`) |
| 17 | 1 | u8 | `rows` | Screen height in maps (`1..255`), with `columns * rows <= 256` |
| 18 | 1 | u8 | `tile_size` | Tile edge length in pixels; `16` in version 1 |
| 19 | 1 | u8 | `reserved_0` | Reserved (`0`) |
| 20 | 4 | u32 | `fps_numerator` | Frame rate numerator (`>= 1`) |
| 24 | 4 | u32 | `fps_denominator` | Frame rate denominator (`>= 1`), allowing fractional rates such as `30000 / 1001` |
| 28 | 4 | u32 | `frame_count` | Total number of frames in the file (`>= 1`) |
| 32 | 4 | u32 | `block_count` | Total number of compressed blocks in the file (`>= 1`) |
| 36 | 4 | u32 | `reserved_1` | Reserved (`0`) |
| 40 | 8 | u64 | `index_offset` | Byte offset of the block index from the start of the file (`>= 64`) |
| 48 | 16 | bytes | `reserved_2` | Reserved (`0`) |

## Blocks

Blocks are stored back to back starting at byte offset `64` and ending at `index_offset`. Each block begins with a key
frame and contains all subsequent delta frames up to the next key frame.

### Block header (16 bytes)

| Offset | Size | Type | Name | Meaning |
|---|---|---|---|---|
| 0 | 4 | u32 | `compressed_size` | Length of the zstd payload in bytes (`>= 1`) |
| 4 | 4 | u32 | `decompressed_size` | Exact decompressed length of the block in bytes (`1..67,108,864`) |
| 8 | 4 | u32 | `block_frame_count` | Number of frames encoded inside this block (`>= 1`) |
| 12 | 4 | u32 | `reserved` | Reserved (`0`) |

Immediately following the 16-byte block header are `compressed_size` bytes forming one standard RFC 8878 zstd frame
with a content checksum (bit 2 of `Frame_Header_Descriptor` set) and a declared window size of at most `8,388,608`
bytes.

### Decompressed block payload

Once decompressed, a block is a sequence of `block_frame_count` concatenated frames with no padding between them:

```text
frame := mask [T / 8 bytes], followed by one raw tile [256 bytes] for each bit set to 1
```

- `T / 8` equals `M * 8` bytes, or one 64-bit little-endian bitmask per map.
- The bit for tile `n` is bit `n % 8` of byte `n / 8` (least significant bit first).
- Raw tiles appear in strictly ascending order of tile index `n`.
- Each tile holds 256 raw palette-index bytes, not XOR deltas. Raw tiles allow stateless per-tile palette validation
  and direct memory copies during playback while zstd captures cross-frame redundancy within the block.
- The first frame of every block is a key frame: every bit of its mask is `1`, so it carries all `T` tiles.
- A frame with no changes has an all-zero mask and zero tile bytes.

## Block index

At `index_offset`, the file contains `block_count` fixed 16-byte entries, one per block in file order.

| Offset | Size | Type | Name | Meaning |
|---|---|---|---|---|
| 0 | 8 | u64 | `block_offset` | Byte offset of the block header from the start of the file |
| 8 | 4 | u32 | `first_frame_index` | Zero-based index of the first frame (key frame) in the block |
| 12 | 4 | u32 | `reserved` | Reserved (`0`) |

## Rules for a writer

- A writer must set all reserved fields and reserved flag bits to `0`.
- A writer must set `version` to `1` and `tile_size` to `16`.
- A writer must ensure `columns * rows` is between `1` and `256` inclusive.
- A writer must emit only valid palette indices for the palette identified by `palette_hash`.
- A writer must start every block with a key frame whose mask has all `T` bits set to `1`.
- A writer must open a new block before a block's decompressed size would exceed `67,108,864` bytes.
- A writer must compress each block as a single RFC 8878 zstd frame with content checksum enabled and a window size of
  at most `8,388,608` bytes.
- A writer must ensure the sum of `block_frame_count` across all blocks equals `frame_count`.
- A writer must write `block_count` index entries at `index_offset` with strictly increasing `block_offset` and
  `first_frame_index` values, starting at `block_offset = 64` and `first_frame_index = 0`.
- A writer should place key frames at regular intervals (for example every 5 seconds), because seek latency depends on
  replaying frames from the preceding key frame.

## Rules for a reader

- A reader must validate `magic` (`56 44 46 00`) and refuse any `version` other than `1`.
- A reader must ignore all reserved fields and reserved flag bits.
- A reader must validate every header field, size and offset with overflow-safe arithmetic against the format limits
  and the current file length before allocating any buffer.
- A reader must parse the RFC 8878 zstd frame header and refuse any block whose declared window size exceeds
  `8,388,608` bytes or whose content checksum flag is clear, before passing the payload to a zstd decompressor.
- A reader must stop decompression with an error if the decompressed stream produces fewer or more bytes than
  `decompressed_size`, or if a frame mask declares more tile bytes than remain in the block.
- A reader must verify that the first frame of every block has all `T` mask bits set to `1`.
- A reader must verify that every pixel byte in every decoded tile is a valid index in the active palette.
- A reader must verify every index entry it reads against the file length and `index_offset`.
- A reader should stream blocks with a fixed-size read buffer and read index entries on demand rather than loading the
  whole file into memory, because memory usage then stays bounded independently of video duration.
