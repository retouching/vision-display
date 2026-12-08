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
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

final class PaletteTableTest {
    @ParameterizedTest
    @CsvSource({"1, 21, 0", "1, 21, 5", "1, 21, 6", "26, 1, 0", "26, 3, 0", "27, 0, 0"})
    void resolvesMinecraft121PaletteAcrossSupportedRangeAndFutureVersions(int major, int minor, int patch) {
        var version = new MinecraftVersion(major, minor, patch);

        MapPalette palette = PaletteTable.paletteOf(version);

        assertThat(palette).isSameAs(CoreMapPalette.minecraft1_21());
    }

    @Test
    void refusesVersionOlderThanMinimumSupportedRange() {
        var older = new MinecraftVersion(1, 20, 4);

        assertThatThrownBy(() -> PaletteTable.paletteOf(older))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1.20.4");
    }
}
