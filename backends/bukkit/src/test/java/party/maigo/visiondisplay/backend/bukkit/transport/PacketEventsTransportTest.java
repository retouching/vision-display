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

import static org.assertj.core.api.Assertions.assertThat;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBundle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMapData;
import io.netty.buffer.Unpooled;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.backend.bukkit.TestPacketEvents;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadataTable;
import party.maigo.visiondisplay.backend.bukkit.version.MinecraftVersion;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.transport.MapPatch;
import party.maigo.visiondisplay.core.transport.PreparedPatches;
import party.maigo.visiondisplay.core.viewer.ByteBudget;

final class PacketEventsTransportTest {
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @BeforeAll
    static void initPacketEvents() {
        TestPacketEvents.ensureInitialized();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2048, 2049, 4101})
    void neverPutsMoreThanTheBundleLimitInOneBundle(int patchCount) {
        var channel = new EmbeddedChannel();
        var written = new ArrayList<PacketWrapper<?>>();
        var flushes = new AtomicInteger();
        var transport = transportFor(channel, ConnectionState.PLAY, written, flushes);

        List<MapPatch> patches = new ArrayList<>(patchCount);
        for (int i = 0; i < patchCount; i++) {
            patches.add(new MapPatch(1_000_000 + i, 0, 0, 16, 16, new byte[256]));
        }

        int bytesWritten;
        try (PreparedPatches prepared = transport.prepare(patches)) {
            bytesWritten = transport.send(PLAYER_ID, prepared, 0, patchCount);
        }

        int expectedBundles =
                (patchCount + PacketEventsTransport.MAX_BUNDLE_PACKETS - 1) / PacketEventsTransport.MAX_BUNDLE_PACKETS;
        assertThat(bytesWritten).isEqualTo(patchCount * (256 + ByteBudget.MAP_PACKET_OVERHEAD));
        assertThat(flushes.get()).isEqualTo(1);
        assertThat(written).hasSize(patchCount + 2 * expectedBundles);

        int bundleCount = 0;
        int index = 0;
        while (index < written.size()) {
            assertThat(written.get(index)).isInstanceOf(WrapperPlayServerBundle.class);
            index++;

            int inBundle = 0;
            while (index < written.size() && !(written.get(index) instanceof WrapperPlayServerBundle)) {
                assertThat(written.get(index)).isInstanceOf(WrapperPlayServerMapData.class);
                inBundle++;
                index++;
            }

            assertThat(inBundle).isBetween(1, PacketEventsTransport.MAX_BUNDLE_PACKETS);
            assertThat(written.get(index)).isInstanceOf(WrapperPlayServerBundle.class);
            index++;
            bundleCount++;
        }

        assertThat(bundleCount).isEqualTo(expectedBundles);
        channel.finishAndReleaseAll();
    }

    @Test
    void translatesMapPatchFieldsIntoMapDataWrapper() {
        var channel = new EmbeddedChannel();
        var written = new ArrayList<PacketWrapper<?>>();
        var flushes = new AtomicInteger();
        var transport = transportFor(channel, ConnectionState.PLAY, written, flushes);

        byte[] indices = {12, 13, 14, 15, 16, 17};
        var patch = new MapPatch(1_000_042, 16, 32, 3, 2, indices);

        try (PreparedPatches prepared = transport.prepare(List.of(patch))) {
            transport.send(PLAYER_ID, prepared, 0, 1);
        }

        var mapData = (WrapperPlayServerMapData) written.get(1);
        assertThat(mapData.getMapId()).isEqualTo(1_000_042);
        assertThat(mapData.getX()).isEqualTo(16);
        assertThat(mapData.getZ()).isEqualTo(32);
        assertThat(mapData.getColumns()).isEqualTo(3);
        assertThat(mapData.getRows()).isEqualTo(2);
        assertThat(mapData.isLocked()).isTrue();
        assertThat(mapData.isTrackingPosition()).isFalse();
        assertThat(mapData.getData()).containsExactly(indices);
        channel.finishAndReleaseAll();
    }

    @Test
    void checksPlayStateAndNettyChannelWritability() {
        var channel = new EmbeddedChannel();
        channel.config().setWriteBufferWaterMark(new WriteBufferWaterMark(8, 16));
        var transport = transportFor(channel, ConnectionState.PLAY, new ArrayList<>(), new AtomicInteger());

        assertThat(transport.isWritable(PLAYER_ID)).isTrue();
        assertThat(transport.isWritable(UUID.randomUUID())).isFalse();

        var writeFuture = channel.write(Unpooled.wrappedBuffer(new byte[32]));
        assertThat(writeFuture.isCancelled()).isFalse();
        assertThat(transport.isWritable(PLAYER_ID)).isFalse();

        channel.flush();
        assertThat(transport.isWritable(PLAYER_ID)).isTrue();

        var configTransport =
                transportFor(channel, ConnectionState.CONFIGURATION, new ArrayList<>(), new AtomicInteger());
        assertThat(configTransport.isWritable(PLAYER_ID)).isFalse();
        channel.finishAndReleaseAll();
    }

    @Test
    void returnsZeroWhenPlayerQuitsBeforeSend() {
        var channel = new EmbeddedChannel();
        var written = new ArrayList<PacketWrapper<?>>();
        var flushes = new AtomicInteger();
        var transport = transportFor(channel, ConnectionState.PLAY, written, flushes);

        var patch = new MapPatch(1_000_000, 0, 0, 16, 16, new byte[256]);
        int bytesWritten;
        try (PreparedPatches prepared = transport.prepare(List.of(patch))) {
            bytesWritten = transport.send(UUID.randomUUID(), prepared, 0, 1);
        }

        assertThat(bytesWritten).isZero();
        assertThat(written).isEmpty();
        assertThat(flushes.get()).isZero();
        channel.finishAndReleaseAll();
    }

    @Test
    void sendsSpawnAndDestroyItemFramePackets() {
        var channel = new EmbeddedChannel();
        var written = new ArrayList<PacketWrapper<?>>();
        var flushes = new AtomicInteger();
        var transport = transportFor(channel, ConnectionState.PLAY, written, flushes);
        var layout =
                ScreenLayout.create(new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 2, 1), 300, 1_000_000);

        transport.spawnItemFrames(PLAYER_ID, layout);
        assertThat(written).hasSize(6);
        assertThat(written.getFirst()).isInstanceOf(WrapperPlayServerBundle.class);
        assertThat(written.getLast()).isInstanceOf(WrapperPlayServerBundle.class);
        assertThat(flushes.get()).isEqualTo(1);

        written.clear();
        transport.destroyItemFrames(PLAYER_ID, layout);
        assertThat(written).hasSize(1);
        assertThat(((WrapperPlayServerDestroyEntities) written.getFirst()).getEntityIds())
                .containsExactly(300, 301);
        assertThat(flushes.get()).isEqualTo(2);
        channel.finishAndReleaseAll();
    }

    private static PacketEventsTransport transportFor(
            EmbeddedChannel channel, ConnectionState state, List<PacketWrapper<?>> written, AtomicInteger flushes) {
        Map<UUID, Object> channels = new HashMap<>();
        channels.put(PLAYER_ID, channel);

        var user = new User(channel, state, ClientVersion.V_1_21, new UserProfile(PLAYER_ID, "Tester"));
        Map<Object, User> users = new HashMap<>();
        users.put(channel, user);

        return new PacketEventsTransport(
                channels::get,
                users::get,
                (wrapper, ignoredChannel) -> new Object[] {wrapper},
                (ignoredChannel, packet) -> written.add((PacketWrapper<?>) packet),
                (ignoredChannel, task) -> task.run(),
                ignoredChannel -> flushes.incrementAndGet(),
                ItemFrameMetadataTable.at(MinecraftVersion.V_1_21));
    }
}
