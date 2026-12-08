/*
 * Copyright 2026 retouching
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package party.maigo.visiondisplay.core.format;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.replikativ.zstd.ZstdJavaOutputStream;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Streaming writer for version 1 Vision Display Format ({@code .vf}) files (L14, S9).
 *
 * <p>Not thread-safe; intended for single-threaded encoding.
 */
public final class VfWriter implements AutoCloseable {
    private static final byte[] MAGIC = {'V', 'D', 'F', 0};

    private final FileChannel channel;
    private final int columns;
    private final int rows;
    private final int mapCount;
    private final int frameBytes;
    private final int maskBytes;
    private final int fpsNumerator;
    private final int fpsDenominator;
    private final MapPalette palette;
    private final boolean loopRecommended;
    private final int keyframeInterval;

    private final byte[] previousFrame;
    private final long[] maskScratch;
    private final byte[] maskBytesScratch;
    private final ByteArrayOutputStream blockBuffer = new ByteArrayOutputStream();
    private final List<VfIndexEntry> index = new ArrayList<>();

    private int totalFrames;
    private int currentBlockFrames;
    private int currentBlockFirstFrame;
    private long currentWriteOffset = VfHeader.HEADER_BYTES;
    private boolean finished;
    private boolean closed;

    /**
     * Opens or creates {@code file} for writing a version 1 {@code .vf} video.
     *
     * @param file destination file path
     * @param columns screen width in maps ({@code 1..255})
     * @param rows screen height in maps ({@code 1..255}, {@code columns * rows <= 256})
     * @param fpsNumerator frame rate numerator ({@code >= 1})
     * @param fpsDenominator frame rate denominator ({@code >= 1})
     * @param palette target map palette
     * @param loopRecommended whether bit 0 of header flags is set
     * @param keyframeInterval maximum frames per block before opening a new key frame block ({@code >= 1})
     * @throws IOException if the file cannot be opened
     */
    public VfWriter(
            Path file,
            int columns,
            int rows,
            int fpsNumerator,
            int fpsDenominator,
            MapPalette palette,
            boolean loopRecommended,
            int keyframeInterval)
            throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(palette, "palette");

        if (columns < 1 || columns > 255 || rows < 1 || rows > 255) {
            throw new InvalidVfException("vf writer refused: invalid dimensions " + columns + "x" + rows);
        }

        int maps = Math.multiplyExact(columns, rows);
        if (maps > VfHeader.MAX_MAPS) {
            throw new InvalidVfException("vf writer refused: " + maps + " maps exceeds limit " + VfHeader.MAX_MAPS);
        }
        if (fpsNumerator < 1 || fpsDenominator < 1) {
            throw new InvalidVfException("vf writer refused: invalid fps " + fpsNumerator + "/" + fpsDenominator);
        }
        if (keyframeInterval < 1) {
            throw new IllegalArgumentException("keyframeInterval must be at least 1: " + keyframeInterval);
        }

        this.columns = columns;
        this.rows = rows;
        this.mapCount = maps;
        this.frameBytes = Math.multiplyExact(maps, Canvas.MAP_BYTES);
        this.maskBytes = Math.multiplyExact(maps, Long.BYTES);
        this.fpsNumerator = fpsNumerator;
        this.fpsDenominator = fpsDenominator;
        this.palette = palette;
        this.loopRecommended = loopRecommended;
        this.keyframeInterval = keyframeInterval;
        this.previousFrame = new byte[frameBytes];
        this.maskScratch = new long[maps];
        this.maskBytesScratch = new byte[maskBytes];

        this.channel = FileChannel.open(
                file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        writeFully(ByteBuffer.allocate(VfHeader.HEADER_BYTES), 0L);
    }

    /**
     * Encodes and appends one tile-ordered indexed frame.
     *
     * @param tileOrderPixels tile-ordered pixel array of length {@code columns * rows * 16384}
     * @param forceKeyFrame if {@code true}, starts a new block with this frame as a key frame
     * @throws IOException if writing a flushed block fails
     * @throws InvalidVfException if {@code tileOrderPixels} has wrong length or contains an invalid palette index
     */
    public void writeFrame(byte[] tileOrderPixels, boolean forceKeyFrame) throws IOException {
        Objects.requireNonNull(tileOrderPixels, "tileOrderPixels");
        if (finished || closed) {
            throw new IllegalStateException("writer is already finished or closed");
        }
        if (tileOrderPixels.length != frameBytes) {
            throw new InvalidVfException(
                    "vf frame length mismatch: expected " + frameBytes + ", found " + tileOrderPixels.length);
        }

        validatePaletteIndices(tileOrderPixels);

        boolean mustStartBlock = currentBlockFrames == 0 || forceKeyFrame || currentBlockFrames >= keyframeInterval;
        int deltaChangedTiles = 0;

        if (!mustStartBlock) {
            deltaChangedTiles = computeDiffMasks(tileOrderPixels);
            int deltaFrameBytes = Math.addExact(maskBytes, Math.multiplyExact(deltaChangedTiles, Canvas.TILE_BYTES));
            if (Math.addExact(blockBuffer.size(), deltaFrameBytes) > VfHeader.MAX_BLOCK_DECOMPRESSED_BYTES) {
                mustStartBlock = true;
            }
        }

        if (mustStartBlock && currentBlockFrames > 0) {
            flushBlock();
        }

        if (currentBlockFrames == 0) {
            currentBlockFirstFrame = totalFrames;
            Arrays.fill(maskScratch, -1L);
            writeMaskBytes();
            blockBuffer.write(tileOrderPixels, 0, frameBytes);
        } else {
            writeMaskBytes();
            if (deltaChangedTiles > 0) {
                writeMaskedTiles(tileOrderPixels);
            }
        }

        System.arraycopy(tileOrderPixels, 0, previousFrame, 0, frameBytes);
        currentBlockFrames++;
        totalFrames++;
    }

    /**
     * Flushes any pending block, writes the trailing index and writes the final 64-byte header.
     *
     * @throws IOException if writing fails
     * @throws InvalidVfException if no frames were written
     */
    public void finish() throws IOException {
        if (finished) {
            return;
        }
        if (closed) {
            throw new IllegalStateException("writer is closed");
        }
        if (totalFrames == 0) {
            throw new InvalidVfException("vf writer refused: cannot write a file with zero frames");
        }

        if (currentBlockFrames > 0) {
            flushBlock();
        }

        long indexOffset = currentWriteOffset;
        writeIndex();
        writeFinalHeader(indexOffset);
        finished = true;
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }

        closed = true;
        channel.close();
    }

    private void validatePaletteIndices(byte[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            int idx = Byte.toUnsignedInt(pixels[i]);
            if (!palette.isValidIndex(idx)) {
                throw new InvalidVfException("vf pixel index out of palette range at offset " + i + ": " + idx);
            }
        }
    }

    private int computeDiffMasks(byte[] frame) {
        int changed = 0;

        for (int map = 0; map < mapCount; map++) {
            long mask = 0L;
            int mapOffset = map * Canvas.MAP_BYTES;

            for (int tile = 0; tile < Canvas.TILES_PER_MAP; tile++) {
                int from = mapOffset + tile * Canvas.TILE_BYTES;
                int to = from + Canvas.TILE_BYTES;
                if (Arrays.mismatch(previousFrame, from, to, frame, from, to) >= 0) {
                    mask |= 1L << tile;
                }
            }

            maskScratch[map] = mask;
            changed += Long.bitCount(mask);
        }

        return changed;
    }

    private void writeMaskBytes() {
        ByteBuffer buf = ByteBuffer.wrap(maskBytesScratch).order(ByteOrder.LITTLE_ENDIAN);
        for (long mask : maskScratch) {
            buf.putLong(mask);
        }

        blockBuffer.write(maskBytesScratch, 0, maskBytes);
    }

    private void writeMaskedTiles(byte[] frame) {
        for (int map = 0; map < mapCount; map++) {
            long mask = maskScratch[map];
            int mapOffset = map * Canvas.MAP_BYTES;

            while (mask != 0L) {
                int tile = Long.numberOfTrailingZeros(mask);
                blockBuffer.write(frame, mapOffset + tile * Canvas.TILE_BYTES, Canvas.TILE_BYTES);
                mask &= mask - 1L;
            }
        }
    }

    private void flushBlock() throws IOException {
        byte[] raw = blockBuffer.toByteArray();
        if (raw.length > VfHeader.MAX_BLOCK_DECOMPRESSED_BYTES) {
            throw new InvalidVfException("vf block decompressed size exceeds 64 MiB: " + raw.length);
        }

        var compressedOut = new ByteArrayOutputStream();
        try (var zstd = new ZstdJavaOutputStream(compressedOut)) {
            zstd.write(raw);
        }

        byte[] compressed = compressedOut.toByteArray();
        long blockOffset = currentWriteOffset;
        index.add(new VfIndexEntry(blockOffset, currentBlockFirstFrame));

        ByteBuffer blockHeader =
                ByteBuffer.allocate(VfHeader.BLOCK_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        blockHeader.putInt(compressed.length);
        blockHeader.putInt(raw.length);
        blockHeader.putInt(currentBlockFrames);
        blockHeader.putInt(0);
        blockHeader.flip();

        writeFully(blockHeader, currentWriteOffset);
        currentWriteOffset = Math.addExact(currentWriteOffset, VfHeader.BLOCK_HEADER_BYTES);
        writeFully(ByteBuffer.wrap(compressed), currentWriteOffset);
        currentWriteOffset = Math.addExact(currentWriteOffset, compressed.length);

        blockBuffer.reset();
        currentBlockFrames = 0;
    }

    private void writeIndex() throws IOException {
        ByteBuffer entryBuf = ByteBuffer.allocate(VfHeader.INDEX_ENTRY_BYTES).order(ByteOrder.LITTLE_ENDIAN);

        for (VfIndexEntry entry : index) {
            entryBuf.clear();
            entryBuf.putLong(entry.blockOffset());
            entryBuf.putInt(entry.firstFrameIndex());
            entryBuf.putInt(0);
            entryBuf.flip();
            writeFully(entryBuf, currentWriteOffset);
            currentWriteOffset = Math.addExact(currentWriteOffset, VfHeader.INDEX_ENTRY_BYTES);
        }
    }

    private void writeFinalHeader(long indexOffset) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(VfHeader.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        header.put(MAGIC);
        header.putShort((short) VfHeader.VERSION_1);
        header.putShort((short) (loopRecommended ? VfHeader.FLAG_LOOP : 0));

        // Palette hash is stored in big-endian SHA-256 digest byte order (offsets 8..15).
        long hash = palette.hash();
        for (int shift = 56; shift >= 0; shift -= 8) {
            header.put((byte) (hash >>> shift));
        }

        header.put((byte) columns);
        header.put((byte) rows);
        header.put((byte) Canvas.TILE_SIZE);
        header.put((byte) 0);
        header.putInt(fpsNumerator);
        header.putInt(fpsDenominator);
        header.putInt(totalFrames);
        header.putInt(index.size());
        header.putInt(0);
        header.putLong(indexOffset);
        header.position(VfHeader.HEADER_BYTES);
        header.flip();

        writeFully(header, 0L);
    }

    private void writeFully(ByteBuffer buffer, long position) throws IOException {
        long pos = position;
        while (buffer.hasRemaining()) {
            int written = channel.write(buffer, pos);
            pos = Math.addExact(pos, written);
        }
    }
}
