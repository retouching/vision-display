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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

final class VfFormatTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13})
    void roundTripsFramesAndSeeksAcrossBlocks(long seed, @TempDir Path tempDir) throws IOException {
        var random = new SplittableRandom(seed);
        int columns = 2;
        int rows = 1;
        int maps = columns * rows;
        int frameCount = 7;
        byte[][] expected = new byte[frameCount][];
        expected[0] = validNoise(maps, random);

        for (int i = 1; i < frameCount; i++) {
            expected[i] = mutateValidTiles(expected[i - 1], 15, random);
        }

        Path file = tempDir.resolve("roundtrip-" + seed + ".vf");
        try (var writer = new VfWriter(file, columns, rows, 20, 1, PALETTE, true, 3)) {
            for (int i = 0; i < frameCount; i++) {
                writer.writeFrame(expected[i], false);
            }
            writer.finish();
        }

        try (var reader = VfReader.open(file, PALETTE)) {
            VfHeader header = reader.header();
            assertThat(header.version()).isEqualTo(VfHeader.VERSION_1);
            assertThat(header.loopRecommended()).isTrue();
            assertThat(header.paletteHash()).isEqualTo(PALETTE.hash());
            assertThat(header.columns()).isEqualTo(columns);
            assertThat(header.rows()).isEqualTo(rows);
            assertThat(header.tileSize()).isEqualTo(Canvas.TILE_SIZE);
            assertThat(header.fpsNumerator()).isEqualTo(20);
            assertThat(header.fpsDenominator()).isEqualTo(1);
            assertThat(header.frameCount()).isEqualTo(frameCount);
            assertThat(header.blockCount()).isEqualTo(3);

            byte[] canvas = new byte[maps * Canvas.MAP_BYTES];
            long[] dirty = new long[maps];

            for (int i = 0; i < frameCount; i++) {
                VfFrame frame = reader.readNextFrame().orElseThrow();
                assertThat(frame.frameIndex()).isEqualTo(i);
                assertThat(frame.isKeyFrame()).isEqualTo(i % 3 == 0);
                frame.applyTo(canvas, dirty);
                assertThat(canvas).isEqualTo(expected[i]);
            }

            assertThat(reader.readNextFrame()).isEmpty();

            // Seek to a mid-block frame (frame 5 is in block starting at frame 3).
            byte[] seekCanvas = new byte[maps * Canvas.MAP_BYTES];
            reader.seekToFrame(5, seekCanvas);
            assertThat(seekCanvas).isEqualTo(expected[5]);

            VfFrame next = reader.readNextFrame().orElseThrow();
            assertThat(next.frameIndex()).isEqualTo(6);
            next.applyTo(seekCanvas, dirty);
            assertThat(seekCanvas).isEqualTo(expected[6]);
        }
    }

    @Test
    void refusesBadMagicAndUnknownVersion(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 2);
        byte[] bytes = Files.readAllBytes(valid);

        byte[] badMagic = bytes.clone();
        badMagic[0] = 'X';
        Path badMagicFile = tempDir.resolve("bad-magic.vf");
        Files.write(badMagicFile, badMagic);
        assertThatThrownBy(() -> VfReader.open(badMagicFile, PALETTE)).isInstanceOf(InvalidVfException.class);

        byte[] badVersion = bytes.clone();
        putShortLE(badVersion, 4, (short) 2);
        Path badVersionFile = tempDir.resolve("bad-version.vf");
        Files.write(badVersionFile, badVersion);
        assertThatThrownBy(() -> VfReader.open(badVersionFile, PALETTE)).isInstanceOf(InvalidVfException.class);
    }

    @Test
    void refusesHeaderFieldsAtZeroOrOverFormatLimits(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 2);
        byte[] base = Files.readAllBytes(valid);

        // columns = 0
        assertHeaderRefused(tempDir, "cols-0.vf", base, b -> b[16] = 0);
        // rows = 0
        assertHeaderRefused(tempDir, "rows-0.vf", base, b -> b[17] = 0);
        // columns * rows = 17 * 16 = 272 > 256
        assertHeaderRefused(tempDir, "maps-272.vf", base, b -> {
            b[16] = 17;
            b[17] = 16;
        });
        // tileSize != 16
        assertHeaderRefused(tempDir, "tile-8.vf", base, b -> b[18] = 8);
        // fpsNumerator = 0
        assertHeaderRefused(tempDir, "fps-num-0.vf", base, b -> putIntLE(b, 20, 0));
        // fpsDenominator = 0
        assertHeaderRefused(tempDir, "fps-den-0.vf", base, b -> putIntLE(b, 24, 0));
        // frameCount = 0
        assertHeaderRefused(tempDir, "frames-0.vf", base, b -> putIntLE(b, 28, 0));
        // blockCount = 0
        assertHeaderRefused(tempDir, "blocks-0.vf", base, b -> putIntLE(b, 32, 0));
        // indexOffset < 64
        assertHeaderRefused(tempDir, "index-small.vf", base, b -> putLongLE(b, 40, 32L));
        // indexOffset past EOF
        assertHeaderRefused(tempDir, "index-eof.vf", base, b -> putLongLE(b, 40, base.length + 16L));
    }

    @Test
    void refusesBlockWithDeclaredDecompressedSizeOver64MiB(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 1);
        byte[] bytes = Files.readAllBytes(valid);
        putIntLE(bytes, 64 + 4, VfHeader.MAX_BLOCK_DECOMPRESSED_BYTES + 1);
        Path hostile = tempDir.resolve("over-64m.vf");
        Files.write(hostile, bytes);

        assertThatThrownBy(() -> readAll(hostile)).isInstanceOf(InvalidVfException.class);
    }

    @Test
    void refusesZstdFrameWithWindowOver8MiBBeforeAllocating(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 1);
        byte[] bytes = Files.readAllBytes(valid);
        // Block payload starts at offset 80 (64 header + 16 block header).
        // Replace zstd frame header with valid magic + FHD=0x04 (checksum, singleSegment=0) + Window=0x70 (16 MiB).
        bytes[80] = 0x28;
        bytes[81] = (byte) 0xB5;
        bytes[82] = 0x2F;
        bytes[83] = (byte) 0xFD;
        bytes[84] = 0x04;
        bytes[85] = 0x70;
        Path hostile = tempDir.resolve("window-16m.vf");
        Files.write(hostile, bytes);

        assertThatThrownBy(() -> readAll(hostile)).isInstanceOf(InvalidVfException.class);
    }

    @Test
    void refusesCorruptedZstdChecksum(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 2);
        byte[] bytes = Files.readAllBytes(valid);
        int compressedSize =
                ByteBuffer.wrap(bytes, 64, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        bytes[80 + compressedSize - 1] ^= 0x01;
        Path hostile = tempDir.resolve("bad-checksum.vf");
        Files.write(hostile, bytes);

        assertThatThrownBy(() -> readAll(hostile)).isInstanceOf(InvalidVfException.class);
    }

    @Test
    void refusesPixelIndexOutsidePalette(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("invalid-pixel.vf");
        byte[] frame = FrameFixtures.solid(1, (byte) 4);
        frame[10] = (byte) 250; // outside 0..247

        assertThatThrownBy(() -> {
                    try (var writer = new VfWriter(file, 1, 1, 20, 1, PALETTE, false, 10)) {
                        writer.writeFrame(frame, true);
                        writer.finish();
                    }
                })
                .isInstanceOf(InvalidVfException.class);
    }

    @Test
    void refusesTruncatedFileAtEveryHeaderFieldBoundary(@TempDir Path tempDir) throws IOException {
        Path valid = writeValidSample(tempDir.resolve("valid.vf"), 1, 1, 2);
        byte[] full = Files.readAllBytes(valid);
        int[] cutPoints = {0, 3, 4, 6, 8, 16, 19, 20, 28, 32, 40, 48, 63, 64, 72, 79, 85};

        for (int cut : cutPoints) {
            Path truncated = tempDir.resolve("cut-" + cut + ".vf");
            Files.write(truncated, Arrays.copyOf(full, cut));
            assertThatThrownBy(() -> readAll(truncated)).as("cut at " + cut).isInstanceOf(InvalidVfException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
    void mutatedOrTruncatedVfEitherDecodesValidFramesOrThrowsInvalidVf(long seed, @TempDir Path tempDir)
            throws IOException {
        Path valid = writeValidSample(tempDir.resolve("base-" + seed + ".vf"), 1, 1, 3);
        byte[] full = Files.readAllBytes(valid);
        var random = new SplittableRandom(seed);

        byte[] mutated = full.clone();
        if (random.nextBoolean()) {
            int pos = 4 + random.nextInt(mutated.length - 4);
            mutated[pos] ^= (byte) (1 + random.nextInt(255));
        } else {
            int cut = random.nextInt(mutated.length);
            mutated = Arrays.copyOf(mutated, cut);
        }

        Path candidate = tempDir.resolve("mut-" + seed + ".vf");
        Files.write(candidate, mutated);

        try {
            readAll(candidate);
        } catch (InvalidVfException expected) {
            assertThat(expected.getMessage()).isNotBlank();
        }
    }

    private static void readAll(Path file) throws IOException {
        try (var reader = VfReader.open(file, PALETTE)) {
            VfHeader header = reader.header();
            byte[] canvas = new byte[header.mapCount() * Canvas.MAP_BYTES];
            long[] dirty = new long[header.mapCount()];
            Optional<VfFrame> frame = reader.readNextFrame();
            while (frame.isPresent()) {
                frame.orElseThrow().applyTo(canvas, dirty);
                frame = reader.readNextFrame();
            }
        }
    }

    @Test
    void appliesDeltaWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        int maps = 4;
        byte[] canvas = validNoise(maps, random);
        long[] masks = new long[maps];
        long[] dirty = new long[maps];
        byte[] tileData = new byte[maps * Canvas.MAP_BYTES];

        for (int m = 0; m < maps; m++) {
            masks[m] = 0x0F0F_0F0F_0F0F_0F0FL;
        }
        for (int i = 0; i < tileData.length; i++) {
            tileData[i] = (byte) random.nextInt(PALETTE.size());
        }

        for (int i = 0; i < 2_000; i++) {
            VfFrame.applyDelta(masks, tileData, canvas, dirty);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 1_000; i++) {
            VfFrame.applyDelta(masks, tileData, canvas, dirty);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(1_024L);
    }

    @Test
    void readsFramesIntoReusableBuffersWithoutPerFrameAllocation(@TempDir Path tempDir) throws IOException {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Path file = tempDir.resolve("alloc.vf");
        var random = new SplittableRandom(99);
        int totalFrames = 260;
        byte[] current = validNoise(1, random);

        try (var writer = new VfWriter(file, 1, 1, 20, 1, PALETTE, false, totalFrames)) {
            for (int i = 0; i < totalFrames; i++) {
                writer.writeFrame(current, i == 0);
                current = mutateValidTiles(current, 4, random);
            }
            writer.finish();
        }

        long[] masksOut = new long[1];
        byte[] tileDataOut = new byte[Canvas.MAP_BYTES];

        try (VfReader reader = VfReader.open(file, PALETTE)) {
            int warmup = 150;
            for (int i = 0; i < warmup; i++) {
                assertThat(reader.readNextFrameInto(masksOut, tileDataOut)).isGreaterThanOrEqualTo(0);
            }

            int sink = 0;
            long before = threads.getCurrentThreadAllocatedBytes();
            int measured = 50;
            for (int i = 0; i < measured; i++) {
                sink += reader.readNextFrameInto(masksOut, tileDataOut);
            }
            long allocated = threads.getCurrentThreadAllocatedBytes() - before;

            // Within a single decompressed zstd block, VfReader allocates zero bytes per frame (P3).
            assertThat(sink).isPositive();
            assertThat(allocated).isLessThan(1_024L);
        }
    }

    private static Path writeValidSample(Path file, int columns, int rows, int frames) throws IOException {
        var random = new SplittableRandom(42);
        byte[] current = validNoise(columns * rows, random);

        try (var writer = new VfWriter(file, columns, rows, 20, 1, PALETTE, false, 10)) {
            for (int i = 0; i < frames; i++) {
                writer.writeFrame(current, i == 0);
                current = mutateValidTiles(current, 8, random);
            }
            writer.finish();
        }

        return file;
    }

    private static void assertHeaderRefused(Path dir, String name, byte[] base, Consumer<byte[]> mutator)
            throws IOException {
        byte[] copy = base.clone();
        mutator.accept(copy);
        Path file = dir.resolve(name);
        Files.write(file, copy);
        assertThatThrownBy(() -> VfReader.open(file, PALETTE)).as(name).isInstanceOf(InvalidVfException.class);
    }

    private static byte[] validNoise(int maps, SplittableRandom random) {
        byte[] pixels = new byte[maps * Canvas.MAP_BYTES];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (byte) random.nextInt(PALETTE.size());
        }
        return pixels;
    }

    private static byte[] mutateValidTiles(byte[] source, int tileCount, SplittableRandom random) {
        byte[] copy = source.clone();
        int totalTiles = copy.length / Canvas.TILE_BYTES;
        for (int i = 0; i < tileCount; i++) {
            int tile = random.nextInt(totalTiles);
            int offset = tile * Canvas.TILE_BYTES;
            for (int p = 0; p < Canvas.TILE_BYTES; p++) {
                copy[offset + p] = (byte) random.nextInt(PALETTE.size());
            }
        }
        return copy;
    }

    private static void putShortLE(byte[] buf, int offset, short value) {
        ByteBuffer.wrap(buf, offset, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(value);
    }

    private static void putIntLE(byte[] buf, int offset, int value) {
        ByteBuffer.wrap(buf, offset, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(value);
    }

    private static void putLongLE(byte[] buf, int offset, long value) {
        ByteBuffer.wrap(buf, offset, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(value);
    }
}
