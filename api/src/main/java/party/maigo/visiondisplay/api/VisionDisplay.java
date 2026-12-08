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

package party.maigo.visiondisplay.api;

import org.bukkit.Bukkit;
import org.bukkit.Server;

/**
 * Entry point to the Vision Display public API.
 *
 * <p>Vision Display registers its {@link ScreenService} in the Bukkit {@link org.bukkit.plugin.ServicesManager} when
 * enabled and unregisters it when disabled. This class holds no static state.
 *
 * {@snippet file="party/maigo/visiondisplay/api/snippets/ApiSnippets.java" region="first-screen"}
 *
 * @since 0.1.0
 */
public final class VisionDisplay {
    private VisionDisplay() {}

    /**
     * Returns the active {@link ScreenService} registered with the server.
     *
     * <p>This method may be called from any thread.
     *
     * @return the active screen service
     * @throws IllegalStateException if Vision Display is not currently enabled
     * @since 0.1.0
     */
    public static ScreenService service() {
        Server server = Bukkit.getServer();
        if (server == null) {
            throw new IllegalStateException("Vision Display is not enabled");
        }

        ScreenService service = server.getServicesManager().load(ScreenService.class);
        if (service == null) {
            throw new IllegalStateException("Vision Display is not enabled");
        }

        return service;
    }
}
