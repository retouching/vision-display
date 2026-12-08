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

/** Version table mapping Minecraft versions to {@code glow_item_frame} metadata indices via {@code floorEntry} (L16). */
public final class ItemFrameMetadataTable {
    private static final byte INVISIBLE_FLAG = 0x20;
    private static final NavigableMap<MinecraftVersion, ItemFrameMetadata> TABLE = buildTable();

    private ItemFrameMetadataTable() {}

    /**
     * Returns the item frame metadata layout applicable to {@code version}.
     *
     * @param version the running Minecraft version
     * @return the matching metadata layout
     * @throws IllegalStateException if {@code version} is older than Minecraft 1.21
     */
    public static ItemFrameMetadata at(MinecraftVersion version) {
        Objects.requireNonNull(version, "version");

        Map.Entry<MinecraftVersion, ItemFrameMetadata> entry = TABLE.floorEntry(version);
        if (entry == null) {
            throw new IllegalStateException("No item frame metadata entry for " + version);
        }

        return entry.getValue();
    }

    private static NavigableMap<MinecraftVersion, ItemFrameMetadata> buildTable() {
        NavigableMap<MinecraftVersion, ItemFrameMetadata> map = new TreeMap<>();
        map.put(MinecraftVersion.V_1_21, new ItemFrameMetadata(0, INVISIBLE_FLAG, -1, 8, 9));
        map.put(MinecraftVersion.V_1_21_6, new ItemFrameMetadata(0, INVISIBLE_FLAG, 8, 9, 10));

        return Collections.unmodifiableNavigableMap(map);
    }
}
