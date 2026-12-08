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

package party.maigo.visiondisplay.api.source;

import java.time.Duration;
import java.util.Objects;

/**
 * Remote image or animated GIF source fetched from a validated {@link UrlTemplate}.
 *
 * <p>{@link #toString()} prints the redacted form of {@link #template()} and never includes any query string.
 * Instances are immutable and safe to share across threads.
 *
 * @param template the validated URL template
 * @param refresh the refresh interval, or {@link Duration#ZERO} for no periodic refresh
 * @param options how the image is fitted and dithered
 * @since 0.1.0
 */
public record UrlSource(UrlTemplate template, Duration refresh, RenderOptions options) implements ContentSource {
    /**
     * Creates a URL source.
     *
     * @param template the validated URL template
     * @param refresh the refresh interval, or {@link Duration#ZERO} for no periodic refresh
     * @param options how the image is fitted and dithered
     * @throws NullPointerException if {@code template}, {@code refresh} or {@code options} is null
     * @throws IllegalArgumentException if {@code refresh} is negative
     * @since 0.1.0
     */
    public UrlSource {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(refresh, "refresh");
        Objects.requireNonNull(options, "options");

        if (refresh.isNegative()) {
            throw new IllegalArgumentException("refresh interval must not be negative: " + refresh);
        }
    }

    /**
     * Returns a string representation with the URL redacted (no query string).
     *
     * @return the redacted string representation
     * @since 0.1.0
     */
    @Override
    public String toString() {
        return "UrlSource[template=" + template.redacted() + ", refresh=" + refresh + ", options=" + options + "]";
    }
}
