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

package party.maigo.visiondisplay.plugin.settings;

import java.util.Objects;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.media.MediaSettings;
import party.maigo.visiondisplay.media.url.UrlSettings;

/**
 * Immutable validated plugin settings loaded from {@code config.yml} (L15, S15).
 *
 * @param engine validated core engine settings
 * @param media validated media module settings
 * @param url validated URL fetcher settings
 * @param viewDistance default screen view distance in blocks ({@code 1..512})
 * @param updateDistance default screen update distance in blocks ({@code 1..viewDistance})
 */
public record PluginSettings(
        EngineSettings engine, MediaSettings media, UrlSettings url, int viewDistance, int updateDistance) {
    /** Default screen view distance in blocks. */
    public static final int DEFAULT_VIEW_DISTANCE = 64;

    /** Hard ceiling for {@code engine.view-distance} in blocks. */
    public static final int VIEW_DISTANCE_CEILING = 512;

    /** Default screen update distance in blocks. */
    public static final int DEFAULT_UPDATE_DISTANCE = 48;

    /** Hard ceiling for {@code engine.update-distance} in blocks. */
    public static final int UPDATE_DISTANCE_CEILING = 512;

    /** Validates non-null components and distance bounds. */
    public PluginSettings {
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(media, "media");
        Objects.requireNonNull(url, "url");

        if (viewDistance < 1 || viewDistance > VIEW_DISTANCE_CEILING) {
            throw new IllegalArgumentException(
                    "viewDistance must be in [1, " + VIEW_DISTANCE_CEILING + "], found " + viewDistance);
        }
        if (updateDistance < 1 || updateDistance > viewDistance) {
            throw new IllegalArgumentException(
                    "updateDistance must be in [1, " + viewDistance + "], found " + updateDistance);
        }
    }

    /**
     * Returns the default plugin settings.
     *
     * @return default settings
     */
    public static PluginSettings defaults() {
        return new PluginSettings(
                EngineSettings.defaults(),
                MediaSettings.defaults(),
                UrlSettings.defaults(),
                DEFAULT_VIEW_DISTANCE,
                DEFAULT_UPDATE_DISTANCE);
    }

    /** Returns the configured maximum screen width in maps. */
    public int maxScreenColumns() {
        return engine.maxScreenColumns();
    }

    /** Returns the configured maximum screen height in maps. */
    public int maxScreenRows() {
        return engine.maxScreenRows();
    }
}
