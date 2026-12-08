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

import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadata;
import party.maigo.visiondisplay.core.geometry.BlockPosition;
import party.maigo.visiondisplay.core.geometry.MapSlot;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

/** Builds PacketEvents spawn, metadata and destroy packets for packet-only {@code glow_item_frame} walls. */
public final class ItemFramePackets {
    private static final int MAP_ROTATION_NONE = 0;

    private ItemFramePackets() {}

    /**
     * Builds the spawn and metadata packets for every map slot in {@code layout}.
     *
     * @param layout the screen layout
     * @param metadata the version-appropriate metadata indices
     * @return immutable list containing alternating spawn and metadata packets
     */
    public static List<PacketWrapper<?>> spawnPackets(ScreenLayout layout, ItemFrameMetadata metadata) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(metadata, "metadata");

        ScreenFacing facing = layout.geometry().facing();
        int spawnData = facingData(facing);
        BlockFace blockFace = toBlockFace(facing);
        UUID worldId = layout.geometry().world();
        List<PacketWrapper<?>> packets = new ArrayList<>(layout.mapCount() * 2);

        for (MapSlot slot : layout.slots()) {
            BlockPosition pos = slot.position();
            UUID entityUuid = deterministicEntityUuid(worldId, slot.entityId(), pos);

            packets.add(new WrapperPlayServerSpawnEntity(
                    slot.entityId(),
                    Optional.of(entityUuid),
                    EntityTypes.GLOW_ITEM_FRAME,
                    new Vector3d(pos.x(), pos.y(), pos.z()),
                    0.0f,
                    0.0f,
                    0.0f,
                    spawnData,
                    Optional.empty()));

            List<EntityData<?>> entries = new ArrayList<>(metadata.hasDirection() ? 4 : 3);
            entries.add(new EntityData<>(metadata.entityFlagsIndex(), EntityDataTypes.BYTE, metadata.invisibleFlag()));

            if (metadata.hasDirection()) {
                entries.add(new EntityData<>(metadata.directionIndex(), EntityDataTypes.BLOCK_FACE, blockFace));
            }

            entries.add(new EntityData<>(metadata.itemIndex(), EntityDataTypes.ITEMSTACK, filledMap(slot.mapId())));
            entries.add(new EntityData<>(metadata.rotationIndex(), EntityDataTypes.INT, MAP_ROTATION_NONE));

            packets.add(new WrapperPlayServerEntityMetadata(slot.entityId(), entries));
        }

        return List.copyOf(packets);
    }

    /**
     * Builds the destroy packet removing all virtual item frames of {@code layout}.
     *
     * @param layout the screen layout
     * @return the destroy entities packet wrapper
     */
    public static WrapperPlayServerDestroyEntities destroyPacket(ScreenLayout layout) {
        Objects.requireNonNull(layout, "layout");

        int count = layout.mapCount();
        int[] entityIds = new int[count];

        for (int i = 0; i < count; i++) {
            entityIds[i] = layout.entityId(i);
        }

        return new WrapperPlayServerDestroyEntities(entityIds);
    }

    private static ItemStack filledMap(int mapId) {
        return ItemStack.builder()
                .type(ItemTypes.FILLED_MAP)
                .amount(1)
                .component(ComponentTypes.MAP_ID, mapId)
                .build();
    }

    private static int facingData(ScreenFacing facing) {
        return switch (facing) {
            case DOWN -> 0;
            case UP -> 1;
            case NORTH -> 2;
            case SOUTH -> 3;
            case WEST -> 4;
            case EAST -> 5;
        };
    }

    private static BlockFace toBlockFace(ScreenFacing facing) {
        return switch (facing) {
            case DOWN -> BlockFace.DOWN;
            case UP -> BlockFace.UP;
            case NORTH -> BlockFace.NORTH;
            case SOUTH -> BlockFace.SOUTH;
            case WEST -> BlockFace.WEST;
            case EAST -> BlockFace.EAST;
        };
    }

    private static UUID deterministicEntityUuid(UUID worldId, int entityId, BlockPosition pos) {
        long msb = worldId.getMostSignificantBits() ^ ((long) entityId << 32) ^ pos.y();
        long lsb = worldId.getLeastSignificantBits() ^ ((long) pos.x() << 32) ^ (pos.z() & 0xFFFFFFFFL);

        return new UUID(msb, lsb);
    }
}
