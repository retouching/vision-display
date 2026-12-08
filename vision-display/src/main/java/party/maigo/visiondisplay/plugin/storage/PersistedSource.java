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

package party.maigo.visiondisplay.plugin.storage;

import java.util.Objects;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlSource;

/** Closed set of persisted global content sources written to {@code screens.yml}. */
public sealed interface PersistedSource permits PersistedImageSource, PersistedUrlSource, PersistedVideoSource {
    /**
     * Creates a persisted image source entry.
     *
     * @param file relative path inside {@code media/}
     * @param options render options
     * @return the persisted image source
     */
    static PersistedSource image(String file, RenderOptions options) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(options, "options");

        return new PersistedImageSource(file, options.fitMode(), options.ditherMode(), options.alphaThreshold());
    }

    /**
     * Creates a persisted URL source entry.
     *
     * @param source the validated URL source
     * @return the persisted URL source
     */
    static PersistedSource url(UrlSource source) {
        Objects.requireNonNull(source, "source");
        RenderOptions options = source.options();

        return new PersistedUrlSource(
                source.template().raw(),
                source.refresh(),
                options.fitMode(),
                options.ditherMode(),
                options.alphaThreshold());
    }

    /**
     * Creates a persisted video source entry.
     *
     * @param file relative path inside {@code media/}
     * @param looping optional explicit looping override, or {@code null} for the file default
     * @return the persisted video source
     */
    static PersistedSource video(String file, @Nullable Boolean looping) {
        Objects.requireNonNull(file, "file");

        return new PersistedVideoSource(file, looping);
    }
}
