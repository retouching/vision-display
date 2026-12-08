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

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.ApiStatus;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * A registered packet-only map screen in a Minecraft world.
 *
 * <p>A screen displays either a global {@link ContentSource} shared by all viewers or per-player overrides assigned
 * via {@link #setSource(UUID, ContentSource)}. All methods are thread-safe and may be called from any thread without
 * blocking a server thread.
 *
 * {@snippet file="party/maigo/visiondisplay/api/snippets/ApiSnippets.java" region="per-player-source"}
 *
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface Screen {
    /**
     * Returns the identifier of this screen, with the casing provided when it was created.
     *
     * @return the screen identifier
     * @since 0.1.0
     */
    String id();

    /**
     * Returns the plugin that owns this screen.
     *
     * @return the owning plugin
     * @since 0.1.0
     */
    Plugin owner();

    /**
     * Returns the immutable physical placement and map dimensions of this screen.
     *
     * @return the screen geometry
     * @since 0.1.0
     */
    ScreenGeometry geometry();

    /**
     * Replaces the global content source shown to viewers without a per-player override.
     *
     * <p>A cancellable {@link party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent} is fired on the calling
     * thread before the source changes. This method returns before the content is loaded; a loading failure fires a
     * {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent}.
     *
     * @param source the new global content source
     * @throws NullPointerException if {@code source} is null
     * @throws IllegalStateException if this screen was removed
     * @since 0.1.0
     */
    void setSource(ContentSource source);

    /**
     * Replaces the content shown to one player on this screen.
     *
     * <p>The other players keep seeing the global source. The per-player source stays until
     * {@link #clearSource(UUID)} or the removal of this screen, even while the player is offline: the caller owns its
     * lifetime. A cancellable {@link party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent} is fired on the
     * calling thread before the override changes. This method may be called from any thread and returns before the
     * content is loaded; a loading failure fires a {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent}.
     *
     * @param player the unique id of the player
     * @param source the content to show to that player
     * @throws NullPointerException if {@code player} or {@code source} is null
     * @throws IllegalStateException if this screen was removed
     * @since 0.1.0
     */
    void setSource(UUID player, ContentSource source);

    /**
     * Removes any per-player source override for {@code player}, returning that player to the global source.
     *
     * <p>If {@code player} has no override, this method does nothing.
     *
     * @param player the unique id of the player
     * @throws NullPointerException if {@code player} is null
     * @throws IllegalStateException if this screen was removed
     * @since 0.1.0
     */
    void clearSource(UUID player);

    /**
     * Returns the current global content source of this screen, if one has been assigned.
     *
     * @return the global content source, or empty if none
     * @since 0.1.0
     */
    Optional<ContentSource> source();

    /**
     * Returns the effective content source for {@code player}: the player's override if set, or the global source
     * otherwise.
     *
     * @param player the unique id of the player
     * @return the effective source for {@code player}, or empty if neither an override nor a global source is set
     * @throws NullPointerException if {@code player} is null
     * @since 0.1.0
     */
    Optional<ContentSource> source(UUID player);

    /**
     * Returns the playback controller for this screen's global source.
     *
     * @return the playback controller
     * @since 0.1.0
     */
    Playback playback();

    /**
     * Triggers an immediate asynchronous reload of this screen's current source.
     *
     * <p>The returned future is a defensive copy completed on Vision Display's virtual-thread callback executor, never
     * on a server or broadcast thread. If loading fails, the future completes exceptionally with a
     * {@link party.maigo.visiondisplay.api.exception.VisionDisplayException} and a
     * {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent} is fired.
     *
     * @return a future that completes when the reload finishes
     * @throws IllegalStateException if this screen was removed
     * @since 0.1.0
     */
    CompletableFuture<Void> refresh();

    /**
     * Returns an immutable snapshot of runtime statistics for this screen.
     *
     * @return the current screen statistics
     * @since 0.1.0
     */
    ScreenStats stats();

    /**
     * Removes this screen, destroys its fake item frames for all viewers and releases its resources.
     *
     * <p>Calling this method on an already removed screen has no effect.
     *
     * @since 0.1.0
     */
    void remove();
}
