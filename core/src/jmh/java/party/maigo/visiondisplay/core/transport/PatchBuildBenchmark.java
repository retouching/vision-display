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

package party.maigo.visiondisplay.core.transport;

import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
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
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.tile.DirtySet;

/** Measures building {@link MapPatch} lists for one frame of a screen. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class PatchBuildBenchmark {
    private static final UUID WORLD = UUID.fromString("12345678-1234-5678-1234-567812345678");

    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of tiles marked dirty, in percent. */
    @Param({"0", "5", "40", "100"})
    public int changedPercent;

    private Canvas canvas = new Canvas(1, 1);
    private ScreenLayout layout =
            ScreenLayout.create(new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, 1, 1), 1, 2_000_000);
    private DirtySet dirty = new DirtySet(1);
    private final PatchBuilder builder = new PatchBuilder();

    /** Builds the screen layout, canvas and dirty set. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        layout = ScreenLayout.create(new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, maps, 1), 1, 2_000_000);
        canvas = new Canvas(maps, 1);
        byte[] noise = FrameFixtures.noise(maps, random);
        System.arraycopy(noise, 0, canvas.pixels(), 0, noise.length);

        dirty = new DirtySet(maps);
        long[] masks = dirty.masks();
        for (int i = 0; i < maps; i++) {
            masks[i] = FrameFixtures.randomMask(changedPercent, random);
        }
    }

    /**
     * Builds all patches for the dirty tiles of one frame.
     *
     * @return the list of patches
     */
    @Benchmark
    public List<MapPatch> buildPatches() {
        return builder.build(canvas, layout, dirty, 0);
    }
}
