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

package party.maigo.visiondisplay.media.url;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Outcome of a hardened HTTP fetch: either a new response body or a {@code 304 Not Modified} revalidation. */
sealed interface FetchResult permits FetchResult.Modified, FetchResult.NotModified {
    /**
     * A {@code 200 OK} response carrying downloaded bytes and optional HTTP cache validators.
     *
     * <p>Owned by the caller once returned; nothing writes into {@link #body()} afterwards.
     */
    final class Modified implements FetchResult {
        private final byte[] body;
        private final @Nullable String etag;
        private final @Nullable String lastModified;

        Modified(byte[] body, @Nullable String etag, @Nullable String lastModified) {
            this.body = Objects.requireNonNull(body, "body");
            this.etag = etag;
            this.lastModified = lastModified;
        }

        byte[] body() {
            return body;
        }

        @Nullable String etag() {
            return etag;
        }

        @Nullable String lastModified() {
            return lastModified;
        }
    }

    /**
     * A {@code 304 Not Modified} response preserving the previously cached frame.
     *
     * @param etag updated {@code ETag} header if sent by the server
     * @param lastModified updated {@code Last-Modified} header if sent by the server
     */
    record NotModified(@Nullable String etag, @Nullable String lastModified) implements FetchResult {}
}
