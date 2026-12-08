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
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.RenderOptions;

/**
 * Persisted local image source entry stored in {@code screens.yml}.
 *
 * @param file relative path inside {@code media/}
 * @param fitMode how the image is fitted
 * @param ditherMode dithering algorithm
 * @param alphaThreshold alpha threshold in {@code [0, 255]}
 */
record PersistedImageSource(String file, FitMode fitMode, DitherMode ditherMode, int alphaThreshold)
        implements PersistedSource {
    PersistedImageSource {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(fitMode, "fitMode");
        Objects.requireNonNull(ditherMode, "ditherMode");

        if (alphaThreshold < 0 || alphaThreshold > 255) {
            throw new IllegalArgumentException("alphaThreshold must be in [0, 255], found " + alphaThreshold);
        }
    }

    RenderOptions renderOptions() {
        return RenderOptions.builder()
                .fitMode(fitMode)
                .ditherMode(ditherMode)
                .alphaThreshold(alphaThreshold)
                .build();
    }
}
