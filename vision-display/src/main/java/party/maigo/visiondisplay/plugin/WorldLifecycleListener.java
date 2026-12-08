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

package party.maigo.visiondisplay.plugin;

import java.nio.file.Path;
import java.util.Objects;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.plugin.storage.ScreenStorage;

/**
 * Observes world load and unload events so persisted screens wait for their world to load and pause cleanly on unload.
 */
public final class WorldLifecycleListener implements Listener {
    private final Plugin owner;
    private final ScreenService service;
    private final ScreenStorage storage;
    private final Path mediaRoot;

    /**
     * Creates a world lifecycle listener.
     *
     * @param owner the Vision Display plugin
     * @param service the screen service
     * @param storage persisted screen storage
     * @param mediaRoot the plugin {@code media/} folder
     */
    public WorldLifecycleListener(Plugin owner, ScreenService service, ScreenStorage storage, Path mediaRoot) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.service = Objects.requireNonNull(service, "service");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.mediaRoot = Objects.requireNonNull(mediaRoot, "mediaRoot");
    }

    /** Restores any persisted screens belonging to the newly loaded world. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldLoad(WorldLoadEvent event) {
        World world = event.getWorld();
        storage.onWorldLoad(world.getName(), world.getUID(), spec -> service.create(owner, spec), service, mediaRoot);
    }

    /** Removes runtime screens in the unloading world while keeping them persisted. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        storage.onWorldUnload(event.getWorld().getName(), service);
    }
}
