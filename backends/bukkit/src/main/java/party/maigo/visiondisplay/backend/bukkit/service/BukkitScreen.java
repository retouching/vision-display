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

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.backend.bukkit.event.BukkitEvents;
import party.maigo.visiondisplay.core.engine.Engine;

/** Package-private {@link Screen} implementation backed by {@link Engine}. */
final class BukkitScreen implements Screen {
    private final String id;
    private final Plugin owner;
    private final ScreenGeometry geometry;
    private final Engine engine;
    private final BukkitEvents events;
    private final Executor callbacksExecutor;
    private final Consumer<String> onRemove;
    private final Map<UUID, ContentSource> playerSources = new ConcurrentHashMap<>();
    private final AtomicBoolean removed = new AtomicBoolean();
    private final BukkitPlayback playback;
    private volatile @Nullable ContentSource globalSource;

    BukkitScreen(
            String id,
            Plugin owner,
            ScreenGeometry geometry,
            @Nullable ContentSource initialSource,
            Engine engine,
            BukkitEvents events,
            Executor callbacksExecutor,
            Consumer<String> onRemove) {
        this.id = Objects.requireNonNull(id, "id");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        this.globalSource = initialSource;
        this.engine = Objects.requireNonNull(engine, "engine");
        this.events = Objects.requireNonNull(events, "events");
        this.callbacksExecutor = Objects.requireNonNull(callbacksExecutor, "callbacksExecutor");
        this.onRemove = Objects.requireNonNull(onRemove, "onRemove");
        this.playback = new BukkitPlayback(id, engine, removed::get);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Plugin owner() {
        return owner;
    }

    @Override
    public ScreenGeometry geometry() {
        return geometry;
    }

    @Override
    public void setSource(ContentSource source) {
        Objects.requireNonNull(source, "source");
        requireActive();

        if (!events.fireSourceChange(id, null, source)) {
            return;
        }

        globalSource = source;
        CompletableFuture<Void> ignored = engine.setGlobalSource(id, source).exceptionally(failure -> null);
    }

    @Override
    public void setSource(UUID player, ContentSource source) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(source, "source");
        requireActive();

        if (!events.fireSourceChange(id, player, source)) {
            return;
        }

        playerSources.put(player, source);
        CompletableFuture<Void> ignored =
                engine.setPlayerSource(id, player, source).exceptionally(failure -> null);
    }

    @Override
    public void clearSource(UUID player) {
        Objects.requireNonNull(player, "player");
        requireActive();

        if (!playerSources.containsKey(player)) {
            return;
        }

        if (!events.fireSourceChange(id, player, null)) {
            return;
        }

        playerSources.remove(player);
        engine.clearPlayerSource(id, player);
    }

    @Override
    public Optional<ContentSource> source() {
        return Optional.ofNullable(globalSource);
    }

    @Override
    public Optional<ContentSource> source(UUID player) {
        Objects.requireNonNull(player, "player");

        ContentSource override = playerSources.get(player);
        if (override != null) {
            return Optional.of(override);
        }

        return Optional.ofNullable(globalSource);
    }

    @Override
    public Playback playback() {
        return playback;
    }

    @Override
    public CompletableFuture<Void> refresh() {
        requireActive();

        var copy = new CompletableFuture<Void>();

        CompletableFuture<Void> unused = engine.refresh(id)
                .whenCompleteAsync(
                        (ignored, failure) -> {
                            if (failure == null) {
                                copy.complete(null);
                            } else {
                                Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                                        ? failure.getCause()
                                        : failure;
                                VisionDisplayException vdFailure = cause instanceof VisionDisplayException existing
                                        ? existing
                                        : new SourceLoadException("Refresh failed on screen " + id, cause);
                                copy.completeExceptionally(vdFailure);
                            }
                        },
                        callbacksExecutor);

        return copy;
    }

    @Override
    public ScreenStats stats() {
        if (removed.get()) {
            return ScreenStats.builder().build();
        }

        return engine.stats(id);
    }

    @Override
    public void remove() {
        if (removed.compareAndSet(false, true)) {
            playerSources.clear();
            onRemove.accept(id);
        }
    }

    private void requireActive() {
        if (removed.get()) {
            throw new IllegalStateException("screen has been removed: " + id);
        }
    }
}
