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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

final class MapPatchTest {
    @Test
    void holdsMapIdRectangleAndIndices() {
        byte[] indices = new byte[16 * 32];
        indices[0] = 12;
        indices[indices.length - 1] = 44;

        var patch = new MapPatch(2_000_005, 16, 32, 16, 32, indices);

        assertThat(patch.mapId()).isEqualTo(2_000_005);
        assertThat(patch.x()).isEqualTo(16);
        assertThat(patch.y()).isEqualTo(32);
        assertThat(patch.width()).isEqualTo(16);
        assertThat(patch.height()).isEqualTo(32);
        assertThat(patch.indices()).containsExactly(indices);
    }

    @Test
    void refusesOutOfBoundsRectangleOrMismatchedArrayLength() {
        assertThatThrownBy(() -> new MapPatch(1, -1, 0, 16, 16, new byte[256]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapPatch(1, 120, 0, 16, 16, new byte[256]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapPatch(1, 0, 0, 16, 16, new byte[255]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapPatch(1, 0, 0, 0, 16, new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapPatch(1, Integer.MAX_VALUE, 0, 1, 1, new byte[1]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MapPatch(1, 0, Integer.MAX_VALUE, 1, 1, new byte[1]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
