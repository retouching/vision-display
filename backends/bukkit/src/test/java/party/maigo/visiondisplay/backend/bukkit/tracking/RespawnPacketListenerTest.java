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

package party.maigo.visiondisplay.backend.bukkit.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.backend.bukkit.TestPacketEvents;

final class RespawnPacketListenerTest {
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000077");

    @BeforeAll
    static void initPacketEvents() {
        TestPacketEvents.ensureInitialized();
    }

    @Test
    void recordsPlayerUuidOnOutboundRespawnPacket() {
        var recorded = new ArrayList<UUID>();
        var listener = new RespawnPacketListener(recorded::add);
        var channel = new EmbeddedChannel();
        var user = new User(channel, ConnectionState.PLAY, ClientVersion.V_1_21, new UserProfile(PLAYER_ID, "Tester"));
        PacketSendEvent event = sendEvent(channel, user, PacketType.Play.Server.RESPAWN);

        listener.onPacketSend(event);

        assertThat(recorded).containsExactly(PLAYER_ID);
        channel.finishAndReleaseAll();
    }

    @Test
    void ignoresNonRespawnOutboundPackets() {
        var recorded = new ArrayList<UUID>();
        var listener = new RespawnPacketListener(recorded::add);
        var channel = new EmbeddedChannel();
        var user = new User(channel, ConnectionState.PLAY, ClientVersion.V_1_21, new UserProfile(PLAYER_ID, "Tester"));
        PacketSendEvent event = sendEvent(channel, user, PacketType.Play.Server.KEEP_ALIVE);

        listener.onPacketSend(event);

        assertThat(recorded).isEmpty();
        channel.finishAndReleaseAll();
    }

    private static PacketSendEvent sendEvent(EmbeddedChannel channel, User user, PacketTypeCommon packetType) {
        return new PacketSendEvent(
                packetType.getId(ClientVersion.V_1_21),
                packetType,
                ServerVersion.V_1_21,
                channel,
                user,
                new Object(),
                Unpooled.EMPTY_BUFFER) {};
    }
}
