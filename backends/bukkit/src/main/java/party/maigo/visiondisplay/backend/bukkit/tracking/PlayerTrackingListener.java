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

import java.util.Objects;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/**
 * Bukkit lifecycle listener forwarding player join, quit, world change and plugin disable facts to
 * {@link PlayerTracker} and the owning-plugin cleanup handler.
 *
 * <p>Never listens to {@code PlayerMoveEvent} (P11).
 */
public final class PlayerTrackingListener implements Listener {
    private final PlayerTracker tracker;
    private final Consumer<Plugin> onPluginDisabled;

    /**
     * Creates a Bukkit lifecycle listener.
     *
     * @param tracker the player tracker
     * @param onPluginDisabled callback invoked when any plugin disables so its owned screens are removed
     */
    public PlayerTrackingListener(PlayerTracker tracker, Consumer<Plugin> onPluginDisabled) {
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        this.onPluginDisabled = Objects.requireNonNull(onPluginDisabled, "onPluginDisabled");
    }

    /**
     * Handles a player joining the server.
     *
     * @param event the join event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        tracker.onPlayerJoin(player.getUniqueId(), player.getWorld().getUID());
    }

    /**
     * Handles a player quitting the server.
     *
     * @param event the quit event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerQuit(PlayerQuitEvent event) {
        tracker.onPlayerQuit(event.getPlayer().getUniqueId());
    }

    /**
     * Handles a player changing worlds.
     *
     * @param event the world change event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        tracker.onPlayerWorldChange(player.getUniqueId(), player.getWorld().getUID());
    }

    /**
     * Removes screens owned by a plugin when that plugin disables.
     *
     * @param event the plugin disable event
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPluginDisable(PluginDisableEvent event) {
        onPluginDisabled.accept(event.getPlugin());
    }
}
