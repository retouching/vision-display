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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

/** Measures streaming zstd decompression and frame reading via {@link VfReader#readNextFrameInto} (P14, P19). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class VfReadBenchmark {
    private static final int FRAMES_IN_BLOCK = 60;

    /** The number of maps of the screen. */
    @Param({"1", "12"})
    public int maps;

    /** The share of tiles changing per delta frame, in percent. */
    @Param({"5", "40"})
    public int changedPercent;

    private @Nullable Path tempFile;
    private @Nullable VfReader reader;
    private long[] masks = new long[0];
    private byte[] tileData = new byte[0];

    /** Encodes a synthetic {@code .vf} file and opens a {@link VfReader} over it. */
    @Setup(Level.Trial)
    public void build() throws IOException {
        var random = new SplittableRandom(42);
        int columns = maps == 12 ? 4 : 1;
        int rows = maps / columns;
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(dir);
        Path file = Files.createTempFile(dir, "vd-jmh-", ".vf");
        tempFile = file;

        byte[] current = FrameFixtures.noise(maps, random);
        try (var writer = new VfWriter(file, columns, rows, 20, 1, palette, true, FRAMES_IN_BLOCK)) {
            writer.writeFrame(current, true);
            for (int f = 1; f < FRAMES_IN_BLOCK; f++) {
                current = FrameFixtures.withChangedTiles(current, changedPercent, random);
                writer.writeFrame(current, false);
            }
            writer.finish();
        }

        reader = VfReader.open(file, palette);
        masks = new long[maps];
        tileData = new byte[maps * Canvas.MAP_BYTES];
    }

    /** Closes the reader and deletes the temporary {@code .vf} file. */
    @TearDown(Level.Trial)
    public void tearDown() throws IOException {
        if (reader != null) {
            reader.close();
            reader = null;
        }
        if (tempFile != null) {
            Files.deleteIfExists(tempFile);
            tempFile = null;
        }
    }

    /**
     * Reads and decompresses one frame into caller-owned reusable buffers, rewinding at end of block.
     *
     * @return the number of changed tiles read
     */
    @Benchmark
    public int readFrame() {
        VfReader active = reader;
        if (active == null) {
            throw new IllegalStateException("reader not initialized");
        }

        int changed = active.readNextFrameInto(masks, tileData);
        if (changed < 0) {
            active.rewind();
            changed = active.readNextFrameInto(masks, tileData);
        }

        return changed;
    }
}
