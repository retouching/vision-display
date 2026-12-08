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

package party.maigo.visiondisplay.backend.bukkit.service;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.IntFunction;
import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.backend.bukkit.event.BukkitEvents;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTracker;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

/**
 * Thread-safe Bukkit implementation of {@link ScreenService} delegating to {@link Engine}, {@link BukkitEvents} and
 * {@link PlayerTracker}.
 */
public final class BukkitScreenService implements ScreenService {
    private final Engine engine;
    private final BukkitEvents events;
    private final PlayerTracker tracker;
    private final Executor callbacksExecutor;
    private final IntFunction<int[]> entityIdAllocator;
    private final Map<String, BukkitScreen> screens = new ConcurrentHashMap<>();

    /**
     * Creates a screen service.
     *
     * @param engine the core engine
     * @param events the event dispatcher
     * @param tracker the player tracker
     * @param callbacksExecutor executor on which returned API futures complete (never a server or broadcast thread)
     * @param entityIdAllocator allocates {@code mapCount} distinct server entity ids
     */
    public BukkitScreenService(
            Engine engine,
            BukkitEvents events,
            PlayerTracker tracker,
            Executor callbacksExecutor,
            IntFunction<int[]> entityIdAllocator) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.events = Objects.requireNonNull(events, "events");
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        this.callbacksExecutor = Objects.requireNonNull(callbacksExecutor, "callbacksExecutor");
        this.entityIdAllocator = Objects.requireNonNull(entityIdAllocator, "entityIdAllocator");
    }

    @Override
    public Screen create(Plugin owner, ScreenSpec spec) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(spec, "spec");

        if (!owner.isEnabled()) {
            throw new IllegalStateException("owning plugin is not enabled: " + owner.getName());
        }

        String normalizedId = normalizeId(spec.id());
        if (screens.containsKey(normalizedId)) {
            throw new IllegalArgumentException("screen already exists: " + spec.id());
        }

        EngineSettings settings = engine.settings();
        ScreenGeometry geometry = spec.geometry();
        if (geometry.columns() > settings.maxScreenColumns() || geometry.rows() > settings.maxScreenRows()) {
            throw new IllegalArgumentException("screen size " + geometry.columns() + "x" + geometry.rows()
                    + " exceeds limit " + settings.maxScreenColumns() + "x" + settings.maxScreenRows());
        }

        if (screens.size() >= settings.maxScreens()) {
            throw new IllegalStateException("maximum screen count reached: " + settings.maxScreens());
        }

        if (!events.fireCreate(spec.id(), geometry)) {
            throw new IllegalStateException("screen creation cancelled: " + spec.id());
        }

        int[] entityIds = entityIdAllocator.apply(geometry.mapCount());
        ScreenLayout layout = engine.createScreen(owner.getName(), spec, entityIds);

        var screen = new BukkitScreen(
                spec.id(),
                owner,
                geometry,
                spec.initialSource().orElse(null),
                engine,
                events,
                callbacksExecutor,
                this::onScreenRemoved);

        screens.put(normalizedId, screen);
        tracker.onScreenAdded(spec.id(), layout, spec.viewDistance());

        return screen;
    }

    @Override
    public Optional<Screen> screen(String id) {
        Objects.requireNonNull(id, "id");

        return Optional.ofNullable(screens.get(normalizeId(id)));
    }

    @Override
    public Collection<Screen> screens() {
        return List.copyOf(screens.values());
    }

    @Override
    public MapPalette palette() {
        return engine.palette();
    }

    /**
     * Removes every screen owned by {@code owner} (invoked when that plugin disables).
     *
     * @param owner the disabling plugin
     */
    public void removeScreensOfOwner(Plugin owner) {
        Objects.requireNonNull(owner, "owner");

        for (BukkitScreen screen : List.copyOf(screens.values())) {
            if (screen.owner().equals(owner)) {
                screen.remove();
            }
        }
    }

    private void onScreenRemoved(String id) {
        screens.remove(normalizeId(id));
        engine.removeScreen(id);
        tracker.onScreenRemoved(id);
        events.fireRemove(id);
    }

    private static String normalizeId(String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
