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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.tile.DirtySet;
import party.maigo.visiondisplay.core.tile.TileDiff;

final class PatchBuilderTest {
    private static final UUID WORLD = UUID.fromString("12345678-1234-5678-1234-567812345678");

    @Test
    void returnsEmptyListWhenNoTileIsDirty() {
        var layout = ScreenLayout.create(new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, 2, 2), 1, 100);
        var canvas = new Canvas(2, 2);
        var dirty = new DirtySet(4);
        var builder = new PatchBuilder();

        List<MapPatch> patches = builder.build(canvas, layout, dirty, 0);

        assertThat(patches).isEmpty();
    }

    @Test
    void startsPatchOrderAtRequestedMapForFairDelivery() {
        var layout = ScreenLayout.create(new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, 2, 2), 1, 100);
        var canvas = new Canvas(2, 2);
        var dirty = new DirtySet(4);
        dirty.markAll();
        var builder = new PatchBuilder();

        List<MapPatch> patches = builder.build(canvas, layout, dirty, 2);

        assertThat(patches).extracting(MapPatch::mapId).containsExactly(102, 103, 100, 101);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
    void applyingBuiltPatchesToPreviousFrameReproducesTargetFrame(long seed) {
        var random = new SplittableRandom(seed);
        int columns = 3;
        int rows = 2;
        int mapCount = columns * rows;
        int baseMapId = 2_000_000;
        var layout = ScreenLayout.create(
                new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, columns, rows), 1, baseMapId);

        byte[] previousTileOrder = FrameFixtures.noise(mapCount, random);
        byte[] targetTileOrder = FrameFixtures.withChangedTiles(previousTileOrder, 40, random);

        var canvas = new Canvas(columns, rows);
        System.arraycopy(previousTileOrder, 0, canvas.pixels(), 0, previousTileOrder.length);

        var dirty = new DirtySet(mapCount);
        TileDiff.diffScreen(canvas.pixels(), targetTileOrder, dirty.masks());

        var builder = new PatchBuilder();
        List<MapPatch> patches = builder.build(canvas, layout, dirty, 0);

        byte[] clientScreen = new byte[previousTileOrder.length];
        Canvas.toScreenRows(previousTileOrder, columns, rows, clientScreen);

        int screenWidth = columns * Canvas.MAP_SIZE;
        for (MapPatch patch : patches) {
            int mapIndex = patch.mapId() - baseMapId;
            int mapCol = mapIndex % columns;
            int mapRow = mapIndex / columns;
            int originX = mapCol * Canvas.MAP_SIZE + patch.x();
            int originY = mapRow * Canvas.MAP_SIZE + patch.y();

            for (int py = 0; py < patch.height(); py++) {
                System.arraycopy(
                        patch.indices(),
                        py * patch.width(),
                        clientScreen,
                        (originY + py) * screenWidth + originX,
                        patch.width());
            }
        }

        byte[] expectedScreen = new byte[targetTileOrder.length];
        Canvas.toScreenRows(targetTileOrder, columns, rows, expectedScreen);

        assertThat(clientScreen).isEqualTo(expectedScreen);
    }
}
