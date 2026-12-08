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

import java.util.Collection;
import java.util.Optional;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.ApiStatus;
import party.maigo.visiondisplay.api.palette.MapPalette;

/**
 * Service for creating, looking up and listing packet-only screens managed by Vision Display.
 *
 * <p>Obtain the active instance via {@link VisionDisplay#service()}. Every screen belongs to the {@link Plugin} that
 * created it and is removed automatically when that plugin is disabled. All methods are thread-safe and may be called
 * from any thread.
 *
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface ScreenService {
    /**
     * Creates and registers a new screen owned by {@code owner}.
     *
     * <p>Before registering the screen, a cancellable
     * {@link party.maigo.visiondisplay.api.event.ScreenCreateEvent} is fired on the calling thread. If a listener
     * cancels that event, an {@link IllegalStateException} is thrown and no screen is created.
     *
     * @param owner the plugin that owns the screen
     * @param spec the screen specification
     * @return the created screen
     * @throws NullPointerException if {@code owner} or {@code spec} is null
     * @throws IllegalArgumentException if another screen with the same case-insensitive id already exists, or if the
     *     screen dimensions exceed the configured server limit
     * @throws IllegalStateException if the maximum number of screens has been reached, if {@code owner} is not
     *     enabled, or if creation was cancelled by a listener
     * @since 0.1.0
     */
    Screen create(Plugin owner, ScreenSpec spec);

    /**
     * Looks up a registered screen by its identifier, ignoring case ({@link java.util.Locale#ROOT}).
     *
     * @param id the screen identifier
     * @return the matching screen, or empty if no screen has that identifier
     * @throws NullPointerException if {@code id} is null
     * @since 0.1.0
     */
    Optional<Screen> screen(String id);

    /**
     * Returns an immutable snapshot of all currently registered screens.
     *
     * @return a snapshot collection of registered screens, never null
     * @since 0.1.0
     */
    Collection<Screen> screens();

    /**
     * Returns the Minecraft map colour palette active on this server.
     *
     * @return the active map palette
     * @since 0.1.0
     */
    MapPalette palette();
}
