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

package party.maigo.visiondisplay.core.geometry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;

final class ScreenLayoutTest {
    private static final UUID WORLD = UUID.fromString("12345678-1234-5678-1234-567812345678");

    @Test
    void computesSlotPositionsForSouthFacingScreen() {
        var geometry = new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.SOUTH, 2, 2);

        ScreenLayout layout = ScreenLayout.create(geometry, 100, 2_000_000);

        assertThat(layout.mapCount()).isEqualTo(4);
        assertThat(layout.slot(0, 0).position()).isEqualTo(new BlockPosition(10, 70, 20));
        assertThat(layout.slot(1, 0).position()).isEqualTo(new BlockPosition(11, 70, 20));
        assertThat(layout.slot(0, 1).position()).isEqualTo(new BlockPosition(10, 69, 20));
        assertThat(layout.slot(1, 1).position()).isEqualTo(new BlockPosition(11, 69, 20));
        assertThat(layout.entityId(3)).isEqualTo(103);
        assertThat(layout.mapId(3)).isEqualTo(2_000_003);
    }

    @Test
    void computesSlotPositionsForNorthEastWestUpAndDownFacings() {
        ScreenLayout north = ScreenLayout.create(new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.NORTH, 2, 2), 1, 1);
        ScreenLayout east = ScreenLayout.create(new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.EAST, 2, 2), 1, 1);
        ScreenLayout west = ScreenLayout.create(new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.WEST, 2, 2), 1, 1);
        ScreenLayout up = ScreenLayout.create(new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.UP, 2, 2), 1, 1);
        ScreenLayout down = ScreenLayout.create(new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.DOWN, 2, 2), 1, 1);

        assertThat(north.slot(1, 1).position()).isEqualTo(new BlockPosition(9, 69, 20));
        assertThat(east.slot(1, 1).position()).isEqualTo(new BlockPosition(10, 69, 19));
        assertThat(west.slot(1, 1).position()).isEqualTo(new BlockPosition(10, 69, 21));
        assertThat(up.slot(1, 1).position()).isEqualTo(new BlockPosition(11, 70, 21));
        assertThat(down.slot(1, 1).position()).isEqualTo(new BlockPosition(11, 70, 19));
    }

    @ParameterizedTest
    @EnumSource(ScreenFacing.class)
    void maintainsRightHandedOrientationForEveryFacing(ScreenFacing facing) {
        var geometry = new ScreenGeometry(WORLD, 0, 64, 0, facing, 2, 2);
        ScreenLayout layout = ScreenLayout.create(geometry, 1, 1);

        BlockPosition origin = layout.slot(0, 0).position();
        BlockPosition right = layout.slot(1, 0).position();
        BlockPosition down = layout.slot(0, 1).position();

        int rx = right.x() - origin.x();
        int ry = right.y() - origin.y();
        int rz = right.z() - origin.z();
        int dx = down.x() - origin.x();
        int dy = down.y() - origin.y();
        int dz = down.z() - origin.z();

        int crossX = ry * dz - rz * dy;
        int crossY = rz * dx - rx * dz;
        int crossZ = rx * dy - ry * dx;

        assertThat(crossX).isEqualTo(-layout.normalX());
        assertThat(crossY).isEqualTo(-layout.normalY());
        assertThat(crossZ).isEqualTo(-layout.normalZ());
    }

    @Test
    void detectsWhetherAViewerStandsInFrontOfTheScreen() {
        var geometry = new ScreenGeometry(WORLD, 10, 70, 20, ScreenFacing.SOUTH, 4, 3);
        ScreenLayout layout = ScreenLayout.create(geometry, 1, 1);

        assertThat(layout.isInFront(12.0, 69.0, 25.0)).isTrue();
        assertThat(layout.isInFront(12.0, 69.0, 15.0)).isFalse();
        assertThat(layout.distanceSquaredTo(12.0, 69.0, 25.0)).isLessThan(layout.distanceSquaredTo(12.0, 69.0, 40.0));
    }

    @Test
    void refusesMismatchedIdArraysAndOverflow() {
        var geometry = new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, 2, 2);

        assertThatThrownBy(() -> ScreenLayout.create(geometry, new int[] {1, 2}, new int[] {1, 2, 3, 4}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenLayout.create(geometry, Integer.MAX_VALUE - 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
