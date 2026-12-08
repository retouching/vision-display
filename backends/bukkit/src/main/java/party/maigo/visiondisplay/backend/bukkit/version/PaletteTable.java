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

import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

/** Version table mapping Minecraft versions to their {@link MapPalette} via {@code floorEntry} (L16). */
public final class PaletteTable {
    private static final NavigableMap<MinecraftVersion, MapPalette> TABLE = buildTable();

    private PaletteTable() {}

    /**
     * Returns the map colour palette active on {@code version}.
     *
     * @param version the running Minecraft version
     * @return the map palette
     * @throws IllegalStateException if {@code version} is older than Minecraft 1.21
     */
    public static MapPalette paletteOf(MinecraftVersion version) {
        Objects.requireNonNull(version, "version");

        Map.Entry<MinecraftVersion, MapPalette> entry = TABLE.floorEntry(version);
        if (entry == null) {
            throw new IllegalStateException("No map palette entry for " + version);
        }

        return entry.getValue();
    }

    private static NavigableMap<MinecraftVersion, MapPalette> buildTable() {
        NavigableMap<MinecraftVersion, MapPalette> map = new TreeMap<>();
        map.put(MinecraftVersion.V_1_21, CoreMapPalette.minecraft1_21());

        return Collections.unmodifiableNavigableMap(map);
    }
}
