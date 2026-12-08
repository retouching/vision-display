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

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.replikativ.zstd.ZstdJavaInputStream;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Streaming, bounded-memory reader for version 1 Vision Display Format ({@code .vf}) files (L14, S9, P10, P19).
 *
 * <p>Bounded memory per open reader: at most 8 MiB for the zstd decompression window (pre-validated before allocating),
 * one {@link #VF_READ_BUFFER} (64 KiB) compressed-read buffer, and one frame-sized scratch tile buffer when callers
 * reuse slots. Index entries are read on demand via positional {@link FileChannel#read(ByteBuffer, long)}, so memory
 * never depends on video length (P19).
 *
 * <p>Not thread-safe; confined to the video pool thread driving playback or a single caller.
 */
public final class VfReader implements AutoCloseable {
    /** Compressed-bytes read buffer size per open video (P19). */
    public static final int VF_READ_BUFFER = 64 * 1024;

    private static final int ZSTD_MAGIC = 0xFD2FB528;
    private static final int ZSTD_HEADER_PEEK_BYTES = 18;

    private final Path path;
    private final FileChannel channel;
    private final MapPalette palette;
    private final VfHeader header;
    private final byte[] readBuffer = new byte[VF_READ_BUFFER];
    private final byte[] maskBytesScratch;
    private final ByteBuffer maskBuffer;
    private final long[] seekMaskScratch;
    private final byte[] seekTileScratch;

    private int currentBlockIndex = -1;
    private int nextFrameIndex;
    private int blockFramesRemaining;
    private int blockDecompressedRemaining;
    private long nextBlockOffset = VfHeader.HEADER_BYTES;
    private boolean expectingKeyFrame = true;
    private @Nullable ZstdJavaInputStream blockStream;
    private boolean closed;

    private VfReader(Path path, FileChannel channel, MapPalette palette, VfHeader header) {
        this.path = path;
        this.channel = channel;
        this.palette = palette;
        this.header = header;
        this.maskBytesScratch = new byte[header.maskBytes()];
        this.maskBuffer = ByteBuffer.wrap(this.maskBytesScratch).order(ByteOrder.LITTLE_ENDIAN);
        this.seekMaskScratch = new long[header.mapCount()];
        this.seekTileScratch = new byte[Math.multiplyExact(header.mapCount(), Canvas.MAP_BYTES)];
    }

    /**
     * Opens and validates the header and boundary index entries of {@code path}.
     *
     * @param path path to the {@code .vf} file
     * @param palette active map palette used to verify {@code palette_hash} and every decoded pixel
     * @return an open reader positioned at frame 0
     * @throws InvalidVfException if the file cannot be read or violates the {@code .vf} specification
     */
    public static VfReader open(Path path, MapPalette palette) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(palette, "palette");

        FileChannel channel;
        try {
            channel = FileChannel.open(path, StandardOpenOption.READ);
        } catch (IOException failure) {
            throw new InvalidVfException("vf file unreadable: " + path.getFileName(), failure);
        }

        try {
            long fileSize = channel.size();
            VfHeader header = readAndValidateHeader(channel, fileSize, palette);
            validateBoundaryIndexEntries(channel, fileSize, header);
            return new VfReader(path, channel, palette, header);
        } catch (InvalidVfException invalid) {
            closeQuietly(channel);
            throw invalid;
        } catch (IOException | RuntimeException failure) {
            closeQuietly(channel);
            throw new InvalidVfException("vf header invalid", failure);
        }
    }

    /**
     * Returns the validated file header.
     *
     * @return the header
     */
    public VfHeader header() {
        return header;
    }

    /**
     * Returns the source file path.
     *
     * @return the file path
     */
    public Path path() {
        return path;
    }

    /**
     * Returns the zero-based index of the next frame that will be read.
     *
     * @return next frame index
     */
    public int nextFrameIndex() {
        return nextFrameIndex;
    }

    /**
     * Reads the next frame, allocating a {@link VfFrame} of the exact packed tile size.
     *
     * @return the next decoded frame, or empty when all frames have been read
     * @throws InvalidVfException if the file is corrupted, truncated or violates any format rule
     */
    public Optional<VfFrame> readNextFrame() {
        if (closed) {
            throw new IllegalStateException("reader is closed");
        }
        if (nextFrameIndex >= header.frameCount()) {
            return Optional.empty();
        }

        long[] masks = new long[header.mapCount()];
        int frameIndex = nextFrameIndex;
        boolean keyFrame = blockFramesRemaining == 0 || expectingKeyFrame;
        int changedTiles = readNextFrameInto(masks, seekTileScratch);
        byte[] packedTiles = new byte[Math.multiplyExact(changedTiles, Canvas.TILE_BYTES)];
        System.arraycopy(seekTileScratch, 0, packedTiles, 0, packedTiles.length);

        return Optional.of(new VfFrame(frameIndex, keyFrame, masks, packedTiles, changedTiles));
    }

    /**
     * Reads the next frame directly into caller-owned reusable buffers without per-frame allocation (P3, P19).
     *
     * @param masksOut destination array of length {@code header.mapCount()}
     * @param tileDataOut destination buffer of length at least {@code header.mapCount() * Canvas.MAP_BYTES}
     * @return the number of changed tiles written into {@code tileDataOut}, or {@code -1} at end of video
     * @throws InvalidVfException if the file is corrupted, truncated or violates any format rule
     */
    public int readNextFrameInto(long[] masksOut, byte[] tileDataOut) {
        if (closed) {
            throw new IllegalStateException("reader is closed");
        }
        Objects.checkFromIndexSize(0, header.mapCount(), masksOut.length);
        Objects.checkFromIndexSize(0, Math.multiplyExact(header.mapCount(), Canvas.MAP_BYTES), tileDataOut.length);

        if (nextFrameIndex >= header.frameCount()) {
            return -1;
        }

        if (blockFramesRemaining == 0) {
            openNextBlock();
        }

        ZstdJavaInputStream stream = Objects.requireNonNull(blockStream, "blockStream");
        boolean keyFrame = expectingKeyFrame;

        readDecompressedExact(stream, maskBytesScratch, 0, maskBytesScratch.length);
        maskBuffer.clear();
        int changedTiles = 0;

        for (int map = 0; map < header.mapCount(); map++) {
            long mask = maskBuffer.getLong();
            if (keyFrame && mask != -1L) {
                throw new InvalidVfException(
                        "vf block " + currentBlockIndex + " first frame is not a key frame at frame " + nextFrameIndex);
            }

            masksOut[map] = mask;
            changedTiles += Long.bitCount(mask);
        }

        int tileBytes = Math.multiplyExact(changedTiles, Canvas.TILE_BYTES);
        if (tileBytes > blockDecompressedRemaining) {
            throw new InvalidVfException(
                    "vf frame " + nextFrameIndex + " tile data (" + tileBytes + " bytes) exceeds remaining block size");
        }

        if (tileBytes > 0) {
            readDecompressedExact(stream, tileDataOut, 0, tileBytes);
            validatePaletteIndices(tileDataOut, tileBytes);
        }

        expectingKeyFrame = false;
        blockFramesRemaining--;
        nextFrameIndex++;

        if (blockFramesRemaining == 0) {
            finishCurrentBlock(stream);
        }

        return changedTiles;
    }

    /**
     * Seeks to {@code targetFrame} by binary-searching the on-disk index, opening the preceding key-frame block and
     * reconstructing {@code canvasOut} up through {@code targetFrame}. Leaves the reader positioned at
     * {@code targetFrame + 1}.
     *
     * @param targetFrame zero-based target frame index in {@code [0, header.frameCount())}
     * @param canvasOut destination tile-ordered canvas buffer of length {@code header.mapCount() * Canvas.MAP_BYTES}
     * @throws InvalidVfException if the index or block data is invalid
     */
    public void seekToFrame(int targetFrame, byte[] canvasOut) {
        if (closed) {
            throw new IllegalStateException("reader is closed");
        }
        if (targetFrame < 0 || targetFrame >= header.frameCount()) {
            throw new IllegalArgumentException(
                    "targetFrame out of range: " + targetFrame + " (frameCount=" + header.frameCount() + ")");
        }
        Objects.checkFromIndexSize(0, Math.multiplyExact(header.mapCount(), Canvas.MAP_BYTES), canvasOut.length);

        closeBlockStream();

        int blockIdx = findBlockForFrame(targetFrame);
        VfIndexEntry entry = readIndexEntry(blockIdx);
        openBlockAt(blockIdx, entry.blockOffset(), entry.firstFrameIndex());

        while (nextFrameIndex <= targetFrame) {
            readNextFrameInto(seekMaskScratch, seekTileScratch);
            VfFrame.applyDeltaToCanvas(seekMaskScratch, seekTileScratch, canvasOut);
        }
    }

    /**
     * Rewinds the reader back to frame 0 (block 0).
     *
     * @throws InvalidVfException if block 0 cannot be opened
     */
    public void rewind() {
        if (closed) {
            throw new IllegalStateException("reader is closed");
        }

        closeBlockStream();
        currentBlockIndex = -1;
        nextFrameIndex = 0;
        blockFramesRemaining = 0;
        blockDecompressedRemaining = 0;
        nextBlockOffset = VfHeader.HEADER_BYTES;
        expectingKeyFrame = true;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }

        closed = true;
        closeBlockStream();
        closeQuietly(channel);
    }

    private int findBlockForFrame(int targetFrame) {
        int lo = 0;
        int hi = header.blockCount() - 1;
        int best = 0;

        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            VfIndexEntry entry = readIndexEntry(mid);
            if (entry.firstFrameIndex() <= targetFrame) {
                best = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }

        return best;
    }

    private VfIndexEntry readIndexEntry(int blockIdx) {
        try {
            long fileSize = channel.size();
            long entryOffset = Math.addExact(header.indexOffset(), Math.multiplyExact((long) blockIdx, 16L));
            if (Math.addExact(entryOffset, VfHeader.INDEX_ENTRY_BYTES) > fileSize) {
                throw new InvalidVfException("vf index entry " + blockIdx + " extends past end of file");
            }

            ByteBuffer buf = ByteBuffer.allocate(VfHeader.INDEX_ENTRY_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            readChannelFully(channel, buf, entryOffset, fileSize);
            buf.flip();

            long blockOffset = buf.getLong();
            int firstFrame = buf.getInt();

            if (blockOffset < VfHeader.HEADER_BYTES || blockOffset >= header.indexOffset()) {
                throw new InvalidVfException(
                        "vf index entry " + blockIdx + " has out-of-range block offset " + blockOffset);
            }
            if (firstFrame < 0 || firstFrame >= header.frameCount()) {
                throw new InvalidVfException(
                        "vf index entry " + blockIdx + " has out-of-range firstFrameIndex " + firstFrame);
            }

            return new VfIndexEntry(blockOffset, firstFrame);
        } catch (InvalidVfException invalid) {
            throw invalid;
        } catch (IOException | ArithmeticException failure) {
            throw new InvalidVfException("vf index unreadable at entry " + blockIdx, failure);
        }
    }

    private void openNextBlock() {
        int nextBlock = currentBlockIndex + 1;
        if (nextBlock >= header.blockCount()) {
            throw new InvalidVfException("vf unexpected end of blocks before frame " + nextFrameIndex);
        }

        openBlockAt(nextBlock, nextBlockOffset, nextFrameIndex);
    }

    private void openBlockAt(int blockIdx, long blockOffset, int firstFrame) {
        closeBlockStream();

        try {
            long fileSize = channel.size();
            long payloadStart = Math.addExact(blockOffset, VfHeader.BLOCK_HEADER_BYTES);
            if (payloadStart > header.indexOffset() || payloadStart > fileSize) {
                throw new InvalidVfException("vf block " + blockIdx + " header extends past index at " + blockOffset);
            }

            ByteBuffer hdr = ByteBuffer.allocate(VfHeader.BLOCK_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            readChannelFully(channel, hdr, blockOffset, fileSize);
            hdr.flip();

            long compressedSize = Integer.toUnsignedLong(hdr.getInt());
            long decompressedSize = Integer.toUnsignedLong(hdr.getInt());
            long blockFrameCount = Integer.toUnsignedLong(hdr.getInt());

            if (compressedSize < 6L) {
                throw new InvalidVfException("vf block " + blockIdx + " compressed size too small: " + compressedSize);
            }
            if (decompressedSize < 1L || decompressedSize > VfHeader.MAX_BLOCK_DECOMPRESSED_BYTES) {
                throw new InvalidVfException(
                        "vf block " + blockIdx + " decompressed size out of bounds: " + decompressedSize);
            }
            if (blockFrameCount < 1L || blockFrameCount > (long) header.frameCount() - firstFrame) {
                throw new InvalidVfException("vf block " + blockIdx + " frame count out of bounds: " + blockFrameCount);
            }

            long payloadEnd = Math.addExact(payloadStart, compressedSize);
            if (payloadEnd > header.indexOffset() || payloadEnd > fileSize) {
                throw new InvalidVfException("vf block " + blockIdx + " payload extends past index or EOF");
            }

            // Pre-validate RFC 8878 zstd frame header (magic, checksum flag, window <= 8 MiB) before allocating.
            int peekLen = (int) Math.min(ZSTD_HEADER_PEEK_BYTES, compressedSize);
            ByteBuffer peek = ByteBuffer.allocate(peekLen);
            readChannelFully(channel, peek, payloadStart, fileSize);
            validateZstdFrameHeader(peek.array(), peekLen, blockIdx, payloadStart);

            var slice = new ChannelSliceInputStream(channel, payloadStart, payloadEnd, readBuffer);
            this.blockStream = new ZstdJavaInputStream(slice);
            this.currentBlockIndex = blockIdx;
            this.nextFrameIndex = firstFrame;
            this.blockFramesRemaining = Math.toIntExact(blockFrameCount);
            this.blockDecompressedRemaining = Math.toIntExact(decompressedSize);
            this.nextBlockOffset = payloadEnd;
            this.expectingKeyFrame = true;
        } catch (InvalidVfException invalid) {
            throw invalid;
        } catch (IOException | RuntimeException failure) {
            throw new InvalidVfException("vf block " + blockIdx + " invalid at offset " + blockOffset, failure);
        }
    }

    private void readDecompressedExact(ZstdJavaInputStream stream, byte[] dest, int offset, int length) {
        if (length > blockDecompressedRemaining) {
            throw new InvalidVfException("vf block " + currentBlockIndex + " exceeds declared decompressed size");
        }

        int pos = 0;
        try {
            while (pos < length) {
                int read = stream.read(dest, offset + pos, length - pos);
                if (read < 0) {
                    throw new InvalidVfException("vf block " + currentBlockIndex
                            + " truncated during decompression at frame " + nextFrameIndex);
                }
                pos += read;
            }
        } catch (InvalidVfException invalid) {
            throw invalid;
        } catch (IOException | RuntimeException failure) {
            throw new InvalidVfException("vf zstd decompression failed in block " + currentBlockIndex, failure);
        }

        blockDecompressedRemaining -= length;
    }

    private void finishCurrentBlock(ZstdJavaInputStream stream) {
        if (blockDecompressedRemaining != 0) {
            throw new InvalidVfException(
                    "vf block " + currentBlockIndex + " has " + blockDecompressedRemaining + " unread bytes");
        }

        try {
            int extra = stream.read();
            if (extra != -1) {
                throw new InvalidVfException(
                        "vf block " + currentBlockIndex + " inflates past declared decompressed size");
            }
        } catch (InvalidVfException invalid) {
            throw invalid;
        } catch (IOException | RuntimeException failure) {
            throw new InvalidVfException(
                    "vf block " + currentBlockIndex + " zstd checksum or trailer invalid", failure);
        } finally {
            closeBlockStream();
        }
    }

    private void validatePaletteIndices(byte[] data, int length) {
        for (int i = 0; i < length; i++) {
            int idx = Byte.toUnsignedInt(data[i]);
            if (!palette.isValidIndex(idx)) {
                throw new InvalidVfException("vf frame " + nextFrameIndex + " contains invalid palette index " + idx);
            }
        }
    }

    private void closeBlockStream() {
        ZstdJavaInputStream stream = blockStream;
        blockStream = null;
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException | RuntimeException ignored) {
                // Closing an aborted decompression stream must not mask the original failure.
            }
        }
    }

    private static VfHeader readAndValidateHeader(FileChannel channel, long fileSize, MapPalette palette)
            throws IOException {
        if (fileSize < VfHeader.HEADER_BYTES) {
            throw new InvalidVfException("vf file truncated: size " + fileSize + " is smaller than 64-byte header");
        }

        ByteBuffer buf = ByteBuffer.allocate(VfHeader.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        readChannelFully(channel, buf, 0L, fileSize);
        buf.flip();

        if (buf.get() != 'V' || buf.get() != 'D' || buf.get() != 'F' || buf.get() != 0) {
            throw new InvalidVfException("vf header refused: invalid magic bytes");
        }

        int version = Short.toUnsignedInt(buf.getShort());
        int flags = Short.toUnsignedInt(buf.getShort());
        boolean loopRecommended = (flags & VfHeader.FLAG_LOOP) != 0;

        long paletteHash = 0L;
        for (int i = 0; i < 8; i++) {
            paletteHash = (paletteHash << 8) | Byte.toUnsignedLong(buf.get());
        }

        int columns = Byte.toUnsignedInt(buf.get());
        int rows = Byte.toUnsignedInt(buf.get());
        int tileSize = Byte.toUnsignedInt(buf.get());
        buf.get(); // reserved_0
        int fpsNum = checkedPositiveInt(buf.getInt(), "fpsNumerator");
        int fpsDen = checkedPositiveInt(buf.getInt(), "fpsDenominator");
        int frameCount = checkedPositiveInt(buf.getInt(), "frameCount");
        int blockCount = checkedPositiveInt(buf.getInt(), "blockCount");
        buf.getInt(); // reserved_1
        long indexOffset = buf.getLong();

        if (indexOffset < VfHeader.HEADER_BYTES || indexOffset > fileSize) {
            throw new InvalidVfException("vf header refused: indexOffset " + indexOffset + " outside file");
        }

        long indexBytes = Math.multiplyExact((long) blockCount, VfHeader.INDEX_ENTRY_BYTES);
        long indexEnd = Math.addExact(indexOffset, indexBytes);
        if (indexEnd > fileSize) {
            throw new InvalidVfException("vf header refused: block index extends past end of file");
        }

        VfHeader header = new VfHeader(
                version,
                loopRecommended,
                paletteHash,
                columns,
                rows,
                tileSize,
                fpsNum,
                fpsDen,
                frameCount,
                blockCount,
                indexOffset);

        if (header.paletteHash() != palette.hash()) {
            throw new InvalidVfException("vf header refused: palette hash mismatch");
        }

        return header;
    }

    private static void validateBoundaryIndexEntries(FileChannel channel, long fileSize, VfHeader header)
            throws IOException {
        ByteBuffer first = ByteBuffer.allocate(VfHeader.INDEX_ENTRY_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        readChannelFully(channel, first, header.indexOffset(), fileSize);
        first.flip();

        long firstBlockOffset = first.getLong();
        int firstFrame = first.getInt();
        if (firstBlockOffset != VfHeader.HEADER_BYTES || firstFrame != 0) {
            throw new InvalidVfException("vf index entry 0 must start at offset 64 and frame 0");
        }

        if (header.blockCount() > 1) {
            long lastOffset =
                    Math.addExact(header.indexOffset(), Math.multiplyExact((long) (header.blockCount() - 1), 16L));
            ByteBuffer last = ByteBuffer.allocate(VfHeader.INDEX_ENTRY_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            readChannelFully(channel, last, lastOffset, fileSize);
            last.flip();

            long lastBlockOffset = last.getLong();
            int lastFirstFrame = last.getInt();
            if (lastBlockOffset <= VfHeader.HEADER_BYTES || lastBlockOffset >= header.indexOffset()) {
                throw new InvalidVfException("vf last index entry has invalid block offset " + lastBlockOffset);
            }
            if (lastFirstFrame <= 0 || lastFirstFrame >= header.frameCount()) {
                throw new InvalidVfException("vf last index entry has invalid firstFrameIndex " + lastFirstFrame);
            }
        }
    }

    private static void validateZstdFrameHeader(byte[] header, int length, int blockIdx, long offset) {
        if (length < 6) {
            throw new InvalidVfException("vf block " + blockIdx + " zstd frame header truncated at " + offset);
        }

        int magic = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (magic != ZSTD_MAGIC) {
            throw new InvalidVfException("vf block " + blockIdx + " missing zstd magic at " + offset);
        }

        int fhd = Byte.toUnsignedInt(header[4]);
        boolean checksumFlag = (fhd & 0x04) != 0;
        if (!checksumFlag) {
            throw new InvalidVfException("vf block " + blockIdx + " zstd frame missing content checksum at " + offset);
        }

        boolean singleSegment = (fhd & 0x20) != 0;
        long windowBytes;

        if (!singleSegment) {
            int descriptor = Byte.toUnsignedInt(header[5]);
            int exponent = descriptor >>> 3;
            int mantissa = descriptor & 0x07;
            if (10 + exponent >= 63) {
                throw new InvalidVfException("vf block " + blockIdx + " zstd window overflows at " + offset);
            }
            long base = 1L << (10 + exponent);
            windowBytes = base + (base >>> 3) * mantissa;
        } else {
            int fcsFlag = fhd >>> 6;
            int dictIdFlag = fhd & 0x03;
            int dictIdBytes = dictIdFlag == 0 ? 0 : (1 << (dictIdFlag - 1));
            int fcsOffset = 5 + dictIdBytes;
            int fcsBytes = switch (fcsFlag) {
                case 0 -> 1;
                case 1 -> 2;
                case 2 -> 4;
                case 3 -> 8;
                default -> throw new IllegalStateException("unreachable");
            };
            if (fcsOffset + fcsBytes > length) {
                throw new InvalidVfException("vf block " + blockIdx + " zstd single-segment header truncated");
            }
            ByteBuffer buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            windowBytes = switch (fcsFlag) {
                case 0 -> Byte.toUnsignedLong(header[fcsOffset]);
                case 1 -> Short.toUnsignedLong(buf.getShort(fcsOffset)) + 256L;
                case 2 -> Integer.toUnsignedLong(buf.getInt(fcsOffset));
                case 3 -> buf.getLong(fcsOffset);
                default -> throw new IllegalStateException("unreachable");
            };
            if (windowBytes < 0L) {
                throw new InvalidVfException("vf block " + blockIdx + " zstd window overflows");
            }
        }

        if (windowBytes > VfHeader.MAX_ZSTD_WINDOW_BYTES) {
            throw new InvalidVfException("vf block " + blockIdx + " zstd window " + windowBytes + " exceeds limit "
                    + VfHeader.MAX_ZSTD_WINDOW_BYTES);
        }
    }

    private static int checkedPositiveInt(int raw, String name) {
        if (raw < 1) {
            throw new InvalidVfException("vf header refused: " + name + " must be positive, found " + raw);
        }
        return raw;
    }

    private static void readChannelFully(FileChannel channel, ByteBuffer dest, long offset, long fileSize)
            throws IOException {
        long pos = offset;
        while (dest.hasRemaining()) {
            if (pos >= fileSize) {
                throw new InvalidVfException("vf unexpected end of file at offset " + pos);
            }
            int read = channel.read(dest, pos);
            if (read < 0) {
                throw new InvalidVfException("vf unexpected end of file at offset " + pos);
            }
            pos = Math.addExact(pos, read);
        }
    }

    private static void closeQuietly(FileChannel channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // Closing after an error must not replace the primary exception.
        }
    }

    private static final class ChannelSliceInputStream extends InputStream {
        private final FileChannel channel;
        private final long endOffset;
        private final byte[] buffer;
        private long channelPos;
        private int bufPos;
        private int bufLen;

        private ChannelSliceInputStream(FileChannel channel, long startOffset, long endOffset, byte[] sharedBuffer) {
            this.channel = channel;
            this.channelPos = startOffset;
            this.endOffset = endOffset;
            this.buffer = sharedBuffer;
        }

        @Override
        public int read() throws IOException {
            if (bufPos >= bufLen && !refill()) {
                return -1;
            }
            return Byte.toUnsignedInt(buffer[bufPos++]);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return 0;
            }
            if (bufPos >= bufLen && !refill()) {
                return -1;
            }

            int copy = Math.min(len, bufLen - bufPos);
            System.arraycopy(buffer, bufPos, b, off, copy);
            bufPos += copy;
            return copy;
        }

        private boolean refill() throws IOException {
            long remaining = endOffset - channelPos;
            if (remaining <= 0L) {
                return false;
            }

            long currentSize = channel.size();
            if (channelPos >= currentSize) {
                throw new InvalidVfException("vf file truncated during playback at offset " + channelPos);
            }

            int toRead = (int) Math.min(buffer.length, Math.min(remaining, currentSize - channelPos));
            ByteBuffer wrap = ByteBuffer.wrap(buffer, 0, toRead);
            int read = channel.read(wrap, channelPos);
            if (read <= 0) {
                throw new InvalidVfException("vf file truncated during playback at offset " + channelPos);
            }

            channelPos += read;
            bufPos = 0;
            bufLen = read;
            return true;
        }
    }
}
