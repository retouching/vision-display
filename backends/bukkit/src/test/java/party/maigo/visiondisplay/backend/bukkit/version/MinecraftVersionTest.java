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

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

final class MinecraftVersionTest {
    @ParameterizedTest
    @CsvSource({"V_1_21, 1, 21, 0", "V_1_21_5, 1, 21, 5", "V_1_21_6, 1, 21, 6", "V_26_1, 26, 1, 0", "V_26_3, 26, 3, 0"})
    void parsesSupportedServerVersions(ServerVersion serverVersion, int major, int minor, int patch) {
        MinecraftVersion parsed = MinecraftVersion.fromServerVersion(serverVersion);

        assertThat(parsed).isEqualTo(new MinecraftVersion(major, minor, patch));
    }

    @Test
    void refusesUnknownServerVersion() {
        assertThatThrownBy(() -> MinecraftVersion.fromServerVersion(ServerVersion.ERROR))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported server version");
    }

    @Test
    void comparesVersionsInReleaseOrder() {
        var v121 = new MinecraftVersion(1, 21, 0);
        var v1215 = new MinecraftVersion(1, 21, 5);
        var v1216 = new MinecraftVersion(1, 21, 6);
        var v261 = new MinecraftVersion(26, 1, 0);
        var v263 = new MinecraftVersion(26, 3, 0);

        assertThat(v121).isLessThan(v1215);
        assertThat(v1215).isLessThan(v1216);
        assertThat(v1216).isLessThan(v261);
        assertThat(v261).isLessThan(v263);
    }
}
