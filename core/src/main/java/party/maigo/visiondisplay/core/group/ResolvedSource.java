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

package party.maigo.visiondisplay.core.group;

import java.util.Objects;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Key identifying a resolved content source within one screen.
 *
 * <p>Viewers of the same screen whose {@link ResolvedSource} values are equal share one {@link ContentGroup} and one
 * canvas (P9). {@link #toString()} never prints {@code resolvedIdentity} so query strings or tokens cannot leak (S11).
 *
 * @param source the API content source
 * @param resolvedIdentity the opaque identity distinguishing resolved template expansions (empty for non-templated
 *     sources)
 */
public record ResolvedSource(ContentSource source, String resolvedIdentity) {
    /** Validates non-null components. */
    public ResolvedSource {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(resolvedIdentity, "resolvedIdentity");
    }

    /**
     * Wraps a non-templated {@link ContentSource}.
     *
     * @param source the content source
     * @return the resolved source key
     */
    public static ResolvedSource of(ContentSource source) {
        return new ResolvedSource(source, "");
    }

    /**
     * Wraps a {@link ContentSource} with an explicit resolved identity.
     *
     * @param source the content source
     * @param resolvedIdentity the resolved identity
     * @return the resolved source key
     */
    public static ResolvedSource of(ContentSource source, String resolvedIdentity) {
        return new ResolvedSource(source, resolvedIdentity);
    }

    @Override
    public String toString() {
        return "ResolvedSource[source=" + source + "]";
    }
}
