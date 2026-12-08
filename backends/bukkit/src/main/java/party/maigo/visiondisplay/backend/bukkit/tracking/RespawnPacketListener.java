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

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Outbound PacketEvents listener detecting server {@code Respawn} packets on Netty threads.
 *
 * <p>Performs zero allocations for other packets, takes no lock, makes no call into the engine and never logs.
 */
public final class RespawnPacketListener implements PacketListener {
    private final Consumer<UUID> resets;

    /**
     * Creates a respawn packet listener.
     *
     * @param resets lock-free sink recording the UUID of a respawning player
     */
    public RespawnPacketListener(Consumer<UUID> resets) {
        this.resets = Objects.requireNonNull(resets, "resets");
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.RESPAWN) {
            return;
        }

        User user = event.getUser();
        if (user == null) {
            return;
        }

        UUID playerId = user.getUUID();
        if (playerId != null) {
            resets.accept(playerId);
        }
    }
}
