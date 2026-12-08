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

package party.maigo.visiondisplay.backend.bukkit.transport;

import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBundle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMapData;
import java.util.List;
import java.util.Objects;
import party.maigo.visiondisplay.core.transport.MapPatch;
import party.maigo.visiondisplay.core.transport.PreparedPatches;
import party.maigo.visiondisplay.core.viewer.ByteBudget;

/** Prepared batch of PacketEvents map wrappers built once per content group turn (P12). */
final class MapPackets implements PreparedPatches {
    private static final byte MAP_SCALE_CLOSEST = 0;

    private final WrapperPlayServerMapData[] wrappers;
    private final int[] packetBytes;
    private final WrapperPlayServerBundle delimiter;

    private MapPackets(WrapperPlayServerMapData[] wrappers, int[] packetBytes, WrapperPlayServerBundle delimiter) {
        this.wrappers = wrappers;
        this.packetBytes = packetBytes;
        this.delimiter = delimiter;
    }

    static MapPackets from(List<MapPatch> patches) {
        Objects.requireNonNull(patches, "patches");

        int size = patches.size();
        WrapperPlayServerMapData[] wrappers = new WrapperPlayServerMapData[size];
        int[] packetBytes = new int[size];

        for (int i = 0; i < size; i++) {
            MapPatch patch = patches.get(i);
            wrappers[i] = new WrapperPlayServerMapData(
                    patch.mapId(),
                    MAP_SCALE_CLOSEST,
                    false,
                    true,
                    List.of(),
                    patch.width(),
                    patch.height(),
                    patch.x(),
                    patch.y(),
                    patch.indices());
            packetBytes[i] = patch.width() * patch.height() + ByteBudget.MAP_PACKET_OVERHEAD;
        }

        return new MapPackets(wrappers, packetBytes, new WrapperPlayServerBundle());
    }

    int count() {
        return wrappers.length;
    }

    WrapperPlayServerMapData wrapper(int index) {
        return wrappers[index];
    }

    WrapperPlayServerBundle delimiter() {
        return delimiter;
    }

    int byteCount(int from, int count) {
        Objects.checkFromIndexSize(from, count, packetBytes.length);

        int total = 0;
        for (int i = 0; i < count; i++) {
            total += packetBytes[from + i];
        }

        return total;
    }

    @Override
    public void close() {}
}
