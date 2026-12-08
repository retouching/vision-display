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

package party.maigo.visiondisplay.core.tile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

final class DirtySetTest {
    @Test
    void tracksDirtyTilesAcrossMultipleMaps() {
        var dirty = new DirtySet(3);

        assertThat(dirty.isEmpty()).isTrue();
        assertThat(dirty.dirtyTileCount()).isZero();

        dirty.markTile(0, 3, 2);
        dirty.markRect(2, 1, 1, 2, 3);

        assertThat(dirty.isEmpty()).isFalse();
        assertThat(dirty.mask(0)).isEqualTo(1L << (2 * 8 + 3));
        assertThat(dirty.mask(1)).isZero();
        assertThat(dirty.dirtyTileCount()).isEqualTo(7);

        dirty.clearRect(2, 1, 1, 2, 2);

        assertThat(dirty.dirtyTileCount()).isEqualTo(3);

        dirty.clear();

        assertThat(dirty.isEmpty()).isTrue();
    }

    @Test
    void marksAllOrsAndCopiesIndependently() {
        var first = new DirtySet(2);
        var second = new DirtySet(2);

        first.markAll();

        assertThat(first.dirtyTileCount()).isEqualTo(128);
        assertThat(first.mask(0)).isEqualTo(-1L);
        assertThat(first.mask(1)).isEqualTo(-1L);

        second.markTile(0, 0, 0);
        DirtySet copy = second.copy();
        second.clear();

        assertThat(copy.mask(0)).isEqualTo(1L);
        assertThat(second.isEmpty()).isTrue();

        second.orWith(copy);

        assertThat(second.mask(0)).isEqualTo(1L);
    }

    @Test
    void refusesNonPositiveMapCountAndInvalidCoordinates() {
        assertThatThrownBy(() -> new DirtySet(0)).isInstanceOf(IllegalArgumentException.class);
        var dirty = new DirtySet(1);

        assertThatThrownBy(() -> dirty.markTile(0, 8, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dirty.markRect(0, 6, 0, 3, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dirty.markRect(0, Integer.MAX_VALUE, 0, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dirty.clearRect(0, 0, Integer.MAX_VALUE, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
