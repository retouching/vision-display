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

package party.maigo.visiondisplay.core.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.format.VfWriter;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.schedule.ManualTicker;

final class VideoFrameProviderTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final System.Logger LOGGER = System.getLogger("VideoFrameProviderTest");

    @Test
    void decodesAheadOffBroadcastThreadAndReportsUnderrunWhenQueueIsEmpty(@TempDir Path tempDir) throws IOException {
        Path file = writeSolidSequence(tempDir.resolve("seq.vf"), 1, 1, 20, false, 3, new byte[] {4, 8, 12, 16, 20});
        Queue<Runnable> videoTasks = new ArrayDeque<>();
        Executor manualVideoPool = videoTasks::add;

        try (var provider = VideoFrameProvider.open(file, PALETTE, manualVideoPool, LOGGER)) {
            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];

            // Before the video pool runs, advance must never block or read the file: returns false (underrun).
            assertThat(provider.advance(0L, canvas, dirty)).isFalse();
            assertThat(videoTasks).isNotEmpty();

            drain(videoTasks);

            assertThat(provider.advance(0L, canvas, dirty)).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 4));
            assertThat(dirty[0]).isEqualTo(-1L);

            Arrays.fill(dirty, 0L);
            assertThat(provider.advance(50_000_000L, canvas, dirty)).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 8));
        }
    }

    @Test
    void seeksToPrecedingKeyframeAndReconstructsTargetFrame(@TempDir Path tempDir) throws IOException {
        Path file = writeSolidSequence(tempDir.resolve("seek.vf"), 1, 1, 20, false, 3, new byte[] {4, 8, 12, 16, 20});
        Executor direct = Runnable::run;

        try (var provider = VideoFrameProvider.open(file, PALETTE, direct, LOGGER)) {
            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];

            // Frame 4 is at 200ms (4 * 50ms), inside block starting at frame 3.
            provider.seek(200_000_000L);
            assertThat(provider.advance(200_000_000L, canvas, dirty)).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 20));
        }
    }

    @Test
    void decodesNothingWithoutViewersAndResumesFromPrecedingKeyframeOnReturn(@TempDir Path tempDir) throws IOException {
        Path file = writeSolidSequence(tempDir.resolve("p11.vf"), 1, 1, 20, false, 2, new byte[] {4, 8, 12, 16, 20});
        Queue<Runnable> videoTasks = new ArrayDeque<>();
        Executor manualVideoPool = videoTasks::add;

        try (var provider = VideoFrameProvider.open(file, PALETTE, manualVideoPool, LOGGER)) {
            drain(videoTasks);
            provider.onNoViewers();
            videoTasks.clear();

            // While no viewers are present, seek/advance should not schedule decoding work.
            assertThat(videoTasks).isEmpty();

            // Viewer returns at 150ms (frame 3).
            provider.onActiveViewers(150_000_000L);
            assertThat(videoTasks).isNotEmpty();
            drain(videoTasks);

            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];
            assertThat(provider.advance(150_000_000L, canvas, dirty)).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 16));
        }
    }

    @Test
    void marksEndedForNonLoopingVideoAndWrapsForLoopingVideo(@TempDir Path tempDir) throws IOException {
        Path file = writeSolidSequence(tempDir.resolve("end.vf"), 1, 1, 20, false, 2, new byte[] {4, 8, 12});
        Executor direct = Runnable::run;

        try (var provider = VideoFrameProvider.open(file, PALETTE, direct, LOGGER)) {
            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];

            assertThat(provider.durationNanos()).isEqualTo(150_000_000L);
            assertThat(provider.isLooping()).isFalse();

            assertThat(provider.advance(150_000_000L, canvas, dirty)).isTrue();
            assertThat(provider.isEnded()).isTrue();

            provider.setLooping(true);
            provider.seek(0L);
            assertThat(provider.isEnded()).isFalse();
            assertThat(provider.advance(150_000_000L, canvas, dirty)).isTrue();
            assertThat(provider.isEnded()).isFalse();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 4));
        }
    }

    @Test
    void resolverRejectsDimensionMismatchWithInvalidVfException(@TempDir Path tempDir) throws IOException {
        Path file = writeSolidSequence(tempDir.resolve("1x1.vf"), 1, 1, 20, false, 2, new byte[] {4, 8});
        var ticker = new ManualTicker();
        var resolver = new VideoResolver(ticker, LOGGER, Runnable::run);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 2, 1);
        var context = new SourceContext(ScreenLayout.create(geometry, 1, 1), PALETTE);

        assertThatThrownBy(() ->
                        resolver.resolve(ContentSource.video(file), context).join())
                .isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(InvalidVfException.class);
        resolver.stop();
    }

    private static Path writeSolidSequence(
            Path file, int cols, int rows, int fps, boolean loop, int keyframeInterval, byte[] colours)
            throws IOException {
        try (var writer = new VfWriter(file, cols, rows, fps, 1, PALETTE, loop, keyframeInterval)) {
            for (byte colour : colours) {
                writer.writeFrame(FrameFixtures.solid(cols * rows, colour), false);
            }
            writer.finish();
        }

        return file;
    }

    private static void drain(Queue<Runnable> tasks) {
        Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
    }
}
