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

import java.time.Duration;
import java.util.Objects;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlTemplate;

/**
 * Persisted URL source entry stored in {@code screens.yml}.
 *
 * <p>{@link #toString()} prints the redacted URL without any query string (S11).
 *
 * @param url full URL template string persisted to {@code screens.yml}
 * @param refresh periodic refresh interval, or {@link Duration#ZERO} for none
 * @param fitMode how the image is fitted
 * @param ditherMode dithering algorithm
 * @param alphaThreshold alpha threshold in {@code [0, 255]}
 */
record PersistedUrlSource(String url, Duration refresh, FitMode fitMode, DitherMode ditherMode, int alphaThreshold)
        implements PersistedSource {
    PersistedUrlSource {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(refresh, "refresh");
        Objects.requireNonNull(fitMode, "fitMode");
        Objects.requireNonNull(ditherMode, "ditherMode");

        if (refresh.isNegative()) {
            throw new IllegalArgumentException("refresh must not be negative: " + refresh);
        }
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

    @Override
    public String toString() {
        String redacted = redactUrl(url);

        return "PersistedUrlSource[url="
                + redacted
                + ", refresh="
                + refresh
                + ", fitMode="
                + fitMode
                + ", ditherMode="
                + ditherMode
                + ", alphaThreshold="
                + alphaThreshold
                + "]";
    }

    private static String redactUrl(String raw) {
        try {
            return UrlTemplate.parse(raw).redacted();
        } catch (RuntimeException ignored) {
            int queryIndex = raw.indexOf('?');
            return queryIndex >= 0 ? raw.substring(0, queryIndex) : raw;
        }
    }
}
