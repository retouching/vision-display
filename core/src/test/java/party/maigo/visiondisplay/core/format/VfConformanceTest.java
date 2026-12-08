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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

final class VfConformanceTest {
    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final long DOCUMENTED_1_21_PALETTE_HASH = 0x85ec4f59b376c5afL;

    @Test
    void paletteHashMatchesDocumentedHexInPalettesSpec() {
        assertThat(PALETTE.hash()).isEqualTo(DOCUMENTED_1_21_PALETTE_HASH);
    }

    @Test
    void decodesValidMinimalReferenceFile(@TempDir Path tempDir) throws IOException {
        Path file = copyResource("valid-minimal.vf", tempDir);

        try (var reader = VfReader.open(file, PALETTE)) {
            VfHeader header = reader.header();
            assertThat(header.columns()).isEqualTo(1);
            assertThat(header.rows()).isEqualTo(1);
            assertThat(header.fpsNumerator()).isEqualTo(20);
            assertThat(header.fpsDenominator()).isEqualTo(1);
            assertThat(header.frameCount()).isEqualTo(1);
            assertThat(header.blockCount()).isEqualTo(1);
            assertThat(header.loopRecommended()).isFalse();

            byte[] canvas = new byte[Canvas.MAP_BYTES];
            long[] dirty = new long[1];
            VfFrame frame0 = reader.readNextFrame().orElseThrow();
            frame0.applyTo(canvas, dirty);

            assertThat(frame0.isKeyFrame()).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(1, (byte) 34));
            assertThat(reader.readNextFrame()).isEmpty();
        }
    }

    @Test
    void decodesValidDeltaMultiblockReferenceFile(@TempDir Path tempDir) throws IOException {
        Path file = copyResource("valid-delta-multiblock.vf", tempDir);

        try (var reader = VfReader.open(file, PALETTE)) {
            VfHeader header = reader.header();
            assertThat(header.columns()).isEqualTo(2);
            assertThat(header.rows()).isEqualTo(1);
            assertThat(header.frameCount()).isEqualTo(4);
            assertThat(header.blockCount()).isEqualTo(2);
            assertThat(header.loopRecommended()).isTrue();

            byte[] canvas = new byte[2 * Canvas.MAP_BYTES];
            long[] dirty = new long[2];

            VfFrame f0 = reader.readNextFrame().orElseThrow();
            f0.applyTo(canvas, dirty);
            assertThat(f0.isKeyFrame()).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(2, (byte) 4));

            Arrays.fill(dirty, 0L);
            VfFrame f1 = reader.readNextFrame().orElseThrow();
            f1.applyTo(canvas, dirty);
            assertThat(f1.isKeyFrame()).isFalse();
            assertThat(f1.changedTileCount()).isEqualTo(1);
            assertThat(dirty[0]).isEqualTo(1L);
            assertThat(dirty[1]).isEqualTo(0L);
            byte[] expectedF1 = FrameFixtures.solid(2, (byte) 4);
            Arrays.fill(expectedF1, 0, Canvas.TILE_BYTES, (byte) 18);
            assertThat(canvas).isEqualTo(expectedF1);

            Arrays.fill(dirty, 0L);
            VfFrame f2 = reader.readNextFrame().orElseThrow();
            f2.applyTo(canvas, dirty);
            assertThat(f2.isKeyFrame()).isTrue();
            assertThat(canvas).isEqualTo(FrameFixtures.solid(2, (byte) 12));

            Arrays.fill(dirty, 0L);
            VfFrame f3 = reader.readNextFrame().orElseThrow();
            f3.applyTo(canvas, dirty);
            assertThat(f3.isKeyFrame()).isFalse();
            assertThat(f3.changedTileCount()).isEqualTo(0);
            assertThat(dirty).containsExactly(0L, 0L);
            assertThat(canvas).isEqualTo(FrameFixtures.solid(2, (byte) 12));
            assertThat(reader.readNextFrame()).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "invalid-bad-magic.vf",
                "invalid-oversized-maps.vf",
                "invalid-zstd-window.vf",
                "invalid-bad-checksum.vf",
                "invalid-truncated-header.vf"
            })
    void rejectsInvalidReferenceFile(String name, @TempDir Path tempDir) throws IOException {
        Path file = copyResource(name, tempDir);

        assertThatThrownBy(() -> {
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
                })
                .isInstanceOf(InvalidVfException.class);
    }

    private static Path copyResource(String name, Path dir) throws IOException {
        Path dest = dir.resolve(name);
        try (InputStream in = VfConformanceTest.class.getResourceAsStream("/vf/" + name)) {
            assertThat(in).as("reference resource /vf/" + name).isNotNull();
            Files.copy(in, dest);
        }
        return dest;
    }
}
