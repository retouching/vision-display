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

package party.maigo.visiondisplay.backend.bukkit.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

final class ItemFrameMetadataTableTest {
    @ParameterizedTest
    @CsvSource({
        "1, 21, 0, -1, 8, 9",
        "1, 21, 5, -1, 8, 9",
        "1, 21, 6, 8, 9, 10",
        "1, 21, 11, 8, 9, 10",
        "26, 1, 0, 8, 9, 10",
        "26, 3, 0, 8, 9, 10",
        "27, 0, 0, 8, 9, 10"
    })
    void resolvesMetadataIndicesViaFloorEntry(
            int major, int minor, int patch, int expectedDirection, int expectedItem, int expectedRotation) {
        var version = new MinecraftVersion(major, minor, patch);

        ItemFrameMetadata metadata = ItemFrameMetadataTable.at(version);

        assertThat(metadata.entityFlagsIndex()).isEqualTo(0);
        assertThat(metadata.invisibleFlag()).isEqualTo((byte) 0x20);
        assertThat(metadata.directionIndex()).isEqualTo(expectedDirection);
        assertThat(metadata.hasDirection()).isEqualTo(expectedDirection >= 0);
        assertThat(metadata.itemIndex()).isEqualTo(expectedItem);
        assertThat(metadata.rotationIndex()).isEqualTo(expectedRotation);
    }

    @Test
    void refusesVersionOlderThanMinimumSupportedRange() {
        var older = new MinecraftVersion(1, 20, 6);

        assertThatThrownBy(() -> ItemFrameMetadataTable.at(older))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1.20.6");
    }
}
