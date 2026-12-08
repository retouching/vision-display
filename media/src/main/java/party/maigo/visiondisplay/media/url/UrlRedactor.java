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

import java.net.URI;

/** Strips query strings and fragments from URLs before logging or {@code toString()} output (S11). */
final class UrlRedactor {
    private UrlRedactor() {}

    static String redact(String rawUrl) {
        int cut = rawUrl.length();
        int queryIndex = rawUrl.indexOf('?');
        int fragmentIndex = rawUrl.indexOf('#');

        if (queryIndex >= 0 && queryIndex < cut) {
            cut = queryIndex;
        }
        if (fragmentIndex >= 0 && fragmentIndex < cut) {
            cut = fragmentIndex;
        }

        return rawUrl.substring(0, cut);
    }

    static String redact(URI uri) {
        String scheme = uri.getScheme() != null ? uri.getScheme() : "";
        String host = uri.getHost() != null ? uri.getHost() : "";
        int port = uri.getPort();
        String path = uri.getRawPath() != null ? uri.getRawPath() : "";

        var builder = new StringBuilder(scheme.length() + host.length() + path.length() + 12);
        builder.append(scheme).append("://").append(host);

        if (port != -1) {
            builder.append(':').append(port);
        }

        builder.append(path);

        return builder.toString();
    }
}
