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

package party.maigo.visiondisplay.core.canvas;

import java.util.Arrays;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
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
import org.openjdk.jmh.annotations.Warmup;
import party.maigo.visiondisplay.core.tile.TileDiff;
import party.maigo.visiondisplay.core.tile.TileMerger;

/**
 * Compares the tile-ordered canvas layout ({@code map * 16384 + tile * 256}) against the map-ordered layout
 * ({@code map * 16384 + y * 128 + x}) on apply, compare and patch extraction.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class CanvasLayoutBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of tiles that differ between frames, in percent. */
    @Param({"0", "5", "40", "100"})
    public int changedPercent;

    private Canvas tileCanvas = new Canvas(1, 1);
    private byte[] tileFirst = new byte[0];
    private byte[] tileSecond = new byte[0];

    private byte[] mapCanvas = new byte[0];
    private byte[] mapFirst = new byte[0];
    private byte[] mapSecond = new byte[0];

    private long[] deltaMasks = new long[0];
    private byte[] deltaTiles = new byte[0];
    private final int[] rectScratch = new int[TileMerger.MAX_RECTANGLES_PER_MAP];
    private final byte[] patchScratch = new byte[Canvas.MAP_BYTES];
    private boolean flip;

    /** Builds deterministic tile-ordered and map-ordered frames, canvases and delta payloads. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);

        tileCanvas = new Canvas(maps, 1);
        tileFirst = FrameFixtures.noise(maps, random);
        tileSecond = FrameFixtures.withChangedTiles(tileFirst, changedPercent, random);
        System.arraycopy(tileFirst, 0, tileCanvas.pixels(), 0, tileFirst.length);

        mapFirst = toMapOrder(tileFirst, maps);
        mapSecond = toMapOrder(tileSecond, maps);
        mapCanvas = Arrays.copyOf(mapFirst, mapFirst.length);

        deltaMasks = new long[maps];
        int changedTotal = 0;
        for (int m = 0; m < maps; m++) {
            long mask = FrameFixtures.randomMask(changedPercent, random);
            deltaMasks[m] = mask;
            changedTotal += Long.bitCount(mask);
        }

        deltaTiles = new byte[changedTotal * Canvas.TILE_BYTES];
        for (int i = 0; i < deltaTiles.length; i++) {
            deltaTiles[i] = (byte) random.nextInt(248);
        }
    }

    /**
     * Applies delta tiles to a tile-ordered canvas (one 256-byte copy per dirty tile).
     *
     * @return the number of tiles applied
     */
    @Benchmark
    public int applyTileOrder() {
        byte[] dest = tileCanvas.pixels();
        int srcOffset = 0;
        int applied = 0;

        for (int m = 0; m < maps; m++) {
            long mask = deltaMasks[m];
            int mapBase = m * Canvas.MAP_BYTES;

            while (mask != 0L) {
                int tile = Long.numberOfTrailingZeros(mask);
                System.arraycopy(deltaTiles, srcOffset, dest, mapBase + tile * Canvas.TILE_BYTES, Canvas.TILE_BYTES);
                srcOffset += Canvas.TILE_BYTES;
                applied++;
                mask &= mask - 1L;
            }
        }

        return applied;
    }

    /**
     * Applies delta tiles to a map-ordered canvas (16 row copies of 16 bytes per dirty tile).
     *
     * @return the number of tiles applied
     */
    @Benchmark
    public int applyMapOrder() {
        int srcOffset = 0;
        int applied = 0;

        for (int m = 0; m < maps; m++) {
            long mask = deltaMasks[m];
            int mapBase = m * Canvas.MAP_BYTES;

            while (mask != 0L) {
                int tile = Long.numberOfTrailingZeros(mask);
                int tx = (tile & 7) * Canvas.TILE_SIZE;
                int ty = (tile >>> 3) * Canvas.TILE_SIZE;

                for (int py = 0; py < Canvas.TILE_SIZE; py++) {
                    System.arraycopy(
                            deltaTiles,
                            srcOffset + py * Canvas.TILE_SIZE,
                            mapCanvas,
                            mapBase + (ty + py) * Canvas.MAP_SIZE + tx,
                            Canvas.TILE_SIZE);
                }

                srcOffset += Canvas.TILE_BYTES;
                applied++;
                mask &= mask - 1L;
            }
        }

        return applied;
    }

    /**
     * Compares a whole frame against a tile-ordered canvas and copies differing tiles.
     *
     * @return the number of changed tiles
     */
    @Benchmark
    public int compareTileOrder() {
        byte[] frame = flip ? tileFirst : tileSecond;
        flip = !flip;

        byte[] dest = tileCanvas.pixels();
        int changed = 0;
        for (int m = 0; m < maps; m++) {
            changed += Long.bitCount(TileDiff.changedTiles(dest, frame, m * Canvas.MAP_BYTES));
        }

        return changed;
    }

    /**
     * Compares a whole frame against a map-ordered canvas and copies differing tiles.
     *
     * @return the number of changed tiles
     */
    @Benchmark
    public int compareMapOrder() {
        byte[] frame = flip ? mapFirst : mapSecond;
        flip = !flip;

        int changed = 0;
        for (int m = 0; m < maps; m++) {
            int mapBase = m * Canvas.MAP_BYTES;

            for (int ty = 0; ty < Canvas.TILES_PER_ROW; ty++) {
                int baseY = ty * Canvas.TILE_SIZE;

                for (int tx = 0; tx < Canvas.TILES_PER_ROW; tx++) {
                    int baseX = tx * Canvas.TILE_SIZE;
                    boolean differs = false;

                    for (int py = 0; py < Canvas.TILE_SIZE; py++) {
                        int from = mapBase + (baseY + py) * Canvas.MAP_SIZE + baseX;
                        if (Arrays.mismatch(
                                        mapCanvas, from, from + Canvas.TILE_SIZE, frame, from, from + Canvas.TILE_SIZE)
                                >= 0) {
                            differs = true;
                            break;
                        }
                    }

                    if (differs) {
                        for (int py = 0; py < Canvas.TILE_SIZE; py++) {
                            int from = mapBase + (baseY + py) * Canvas.MAP_SIZE + baseX;
                            System.arraycopy(frame, from, mapCanvas, from, Canvas.TILE_SIZE);
                        }
                        changed++;
                    }
                }
            }
        }

        return changed;
    }

    /**
     * Extracts merged dirty rectangles from a tile-ordered canvas into a row-major scratch buffer.
     *
     * @return the total pixel bytes copied
     */
    @Benchmark
    public int buildPatchesTileOrder() {
        int copiedBytes = 0;

        for (int m = 0; m < maps; m++) {
            int count = TileMerger.mergeMap(deltaMasks[m], rectScratch, 0);

            for (int r = 0; r < count; r++) {
                int packed = rectScratch[r];
                int tx = TileMerger.rectX(packed);
                int ty = TileMerger.rectY(packed);
                int w = TileMerger.rectWidth(packed);
                int h = TileMerger.rectHeight(packed);

                tileCanvas.copyRect(m, tx, ty, w, h, patchScratch, 0);
                copiedBytes += w * h * Canvas.TILE_BYTES;
            }
        }

        return copiedBytes;
    }

    /**
     * Extracts merged dirty rectangles from a map-ordered canvas into a row-major scratch buffer.
     *
     * @return the total pixel bytes copied
     */
    @Benchmark
    public int buildPatchesMapOrder() {
        int copiedBytes = 0;

        for (int m = 0; m < maps; m++) {
            int count = TileMerger.mergeMap(deltaMasks[m], rectScratch, 0);
            int mapBase = m * Canvas.MAP_BYTES;

            for (int r = 0; r < count; r++) {
                int packed = rectScratch[r];
                int x = TileMerger.rectX(packed) * Canvas.TILE_SIZE;
                int y = TileMerger.rectY(packed) * Canvas.TILE_SIZE;
                int wPx = TileMerger.rectWidth(packed) * Canvas.TILE_SIZE;
                int hPx = TileMerger.rectHeight(packed) * Canvas.TILE_SIZE;

                for (int py = 0; py < hPx; py++) {
                    System.arraycopy(mapCanvas, mapBase + (y + py) * Canvas.MAP_SIZE + x, patchScratch, py * wPx, wPx);
                }

                copiedBytes += wPx * hPx;
            }
        }

        return copiedBytes;
    }

    private static byte[] toMapOrder(byte[] tileOrder, int maps) {
        byte[] mapOrder = new byte[tileOrder.length];

        for (int m = 0; m < maps; m++) {
            int mapBase = m * Canvas.MAP_BYTES;

            for (int ty = 0; ty < Canvas.TILES_PER_ROW; ty++) {
                for (int tx = 0; tx < Canvas.TILES_PER_ROW; tx++) {
                    int tileOffset = mapBase + (ty * Canvas.TILES_PER_ROW + tx) * Canvas.TILE_BYTES;
                    int x = tx * Canvas.TILE_SIZE;
                    int y = ty * Canvas.TILE_SIZE;

                    for (int py = 0; py < Canvas.TILE_SIZE; py++) {
                        System.arraycopy(
                                tileOrder,
                                tileOffset + py * Canvas.TILE_SIZE,
                                mapOrder,
                                mapBase + (y + py) * Canvas.MAP_SIZE + x,
                                Canvas.TILE_SIZE);
                    }
                }
            }
        }

        return mapOrder;
    }
}
