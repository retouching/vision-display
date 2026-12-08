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

package party.maigo.visiondisplay.backend.bukkit.itemframe;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.backend.bukkit.TestPacketEvents;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadata;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadataTable;
import party.maigo.visiondisplay.backend.bukkit.version.MinecraftVersion;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

final class ItemFramePacketsTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @BeforeAll
    static void initPacketEvents() {
        TestPacketEvents.ensureInitialized();
    }

    @Test
    void buildsGlowItemFrameSpawnAndMetadataPacketsFor121() {
        var geometry = new ScreenGeometry(WORLD_ID, 10, 64, 20, ScreenFacing.SOUTH, 2, 1);
        ScreenLayout layout = ScreenLayout.create(geometry, 500, 1_000_000);
        ItemFrameMetadata metadata = ItemFrameMetadataTable.at(new MinecraftVersion(1, 21, 5));

        List<PacketWrapper<?>> packets = ItemFramePackets.spawnPackets(layout, metadata);

        assertThat(packets).hasSize(4);

        var spawn0 = (WrapperPlayServerSpawnEntity) packets.get(0);
        assertThat(spawn0.getEntityId()).isEqualTo(500);
        assertThat(spawn0.getEntityType()).isEqualTo(EntityTypes.GLOW_ITEM_FRAME);
        assertThat(spawn0.getData()).isEqualTo(3);
        assertThat(spawn0.getPosition().getX()).isEqualTo(10.0);
        assertThat(spawn0.getPosition().getY()).isEqualTo(64.0);
        assertThat(spawn0.getPosition().getZ()).isEqualTo(20.0);

        var meta0 = (WrapperPlayServerEntityMetadata) packets.get(1);
        assertThat(meta0.getEntityId()).isEqualTo(500);
        List<EntityData<?>> entries = meta0.getEntityMetadata();
        assertThat(entries).hasSize(3);
        assertThat(entries.get(0).getIndex()).isEqualTo(0);
        assertThat(entries.get(0).getValue()).isEqualTo((byte) 0x20);
        assertThat(entries.get(1).getIndex()).isEqualTo(8);
        var item = (ItemStack) entries.get(1).getValue();
        assertThat(item.getType()).isEqualTo(ItemTypes.FILLED_MAP);
        assertThat(item.getComponent(ComponentTypes.MAP_ID)).contains(1_000_000);
        assertThat(entries.get(2).getIndex()).isEqualTo(9);
        assertThat(entries.get(2).getValue()).isEqualTo(0);
    }

    @Test
    void includesHangingDirectionMetadataFor1216AndNewer() {
        var geometry = new ScreenGeometry(WORLD_ID, 0, 70, 0, ScreenFacing.NORTH, 1, 1);
        ScreenLayout layout = ScreenLayout.create(geometry, 700, 1_000_010);
        ItemFrameMetadata metadata = ItemFrameMetadataTable.at(new MinecraftVersion(26, 3, 0));

        List<PacketWrapper<?>> packets = ItemFramePackets.spawnPackets(layout, metadata);

        assertThat(packets).hasSize(2);
        var meta = (WrapperPlayServerEntityMetadata) packets.get(1);
        List<EntityData<?>> entries = meta.getEntityMetadata();
        assertThat(entries).hasSize(4);
        assertThat(entries.get(0).getIndex()).isEqualTo(0);
        assertThat(entries.get(1).getIndex()).isEqualTo(8);
        assertThat(entries.get(1).getValue()).isEqualTo(BlockFace.NORTH);
        assertThat(entries.get(2).getIndex()).isEqualTo(9);
        assertThat(entries.get(3).getIndex()).isEqualTo(10);
    }

    @ParameterizedTest
    @CsvSource({"DOWN, 0", "UP, 1", "NORTH, 2", "SOUTH, 3", "WEST, 4", "EAST, 5"})
    void encodesHangingSpawnDataForEveryFacing(ScreenFacing facing, int expectedData) {
        var geometry = new ScreenGeometry(WORLD_ID, 0, 64, 0, facing, 1, 1);
        ScreenLayout layout = ScreenLayout.create(geometry, 100, 1_000_000);
        ItemFrameMetadata metadata = ItemFrameMetadataTable.at(MinecraftVersion.V_1_21);

        List<PacketWrapper<?>> packets = ItemFramePackets.spawnPackets(layout, metadata);

        var spawn = (WrapperPlayServerSpawnEntity) packets.get(0);
        assertThat(spawn.getData()).isEqualTo(expectedData);
    }

    @Test
    void buildsDestroyPacketWithAllEntityIds() {
        var geometry = new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 2, 2);
        ScreenLayout layout = ScreenLayout.create(geometry, 900, 1_000_000);

        WrapperPlayServerDestroyEntities destroy = ItemFramePackets.destroyPacket(layout);

        assertThat(destroy.getEntityIds()).containsExactly(900, 901, 902, 903);
    }
}
