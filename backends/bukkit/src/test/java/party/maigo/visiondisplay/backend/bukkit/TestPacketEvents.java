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

package party.maigo.visiondisplay.backend.bukkit;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.injector.ChannelInjector;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.manager.server.ServerManager;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.netty.NettyManager;
import io.github.retrooper.packetevents.netty.NettyManagerImpl;
import java.util.concurrent.locks.ReentrantLock;

/** Installs a minimal test-only {@link PacketEventsAPI} so PacketEvents wrappers can be constructed without a server. */
public final class TestPacketEvents {
    private static final ReentrantLock LOCK = new ReentrantLock();

    private TestPacketEvents() {}

    /** Ensures {@link PacketEvents#getAPI()} returns a minimal stub for unit tests. */
    public static void ensureInitialized() {
        LOCK.lock();
        try {
            if (PacketEvents.getAPI() != null) {
                return;
            }

            PacketEvents.setAPI(new StubPacketEventsApi());
        } finally {
            LOCK.unlock();
        }
    }

    private static final class StubPacketEventsApi extends PacketEventsAPI<Object> {
        private final ServerManager serverManager = () -> ServerVersion.V_1_21;
        private final NettyManager nettyManager = new NettyManagerImpl();

        @Override
        public boolean isLoaded() {
            return true;
        }

        @Override
        public void init() {}

        @Override
        public boolean isInitialized() {
            return true;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public Object getPlugin() {
            return this;
        }

        @Override
        public ServerManager getServerManager() {
            return serverManager;
        }

        @Override
        public ProtocolManager getProtocolManager() {
            throw new UnsupportedOperationException("protocol manager unused in stub");
        }

        @Override
        public PlayerManager getPlayerManager() {
            throw new UnsupportedOperationException("player manager unused in stub");
        }

        @Override
        public NettyManager getNettyManager() {
            return nettyManager;
        }

        @Override
        public ChannelInjector getInjector() {
            throw new UnsupportedOperationException("injector unused in stub");
        }
    }
}
