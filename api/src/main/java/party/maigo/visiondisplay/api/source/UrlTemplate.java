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

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Validated {@code http} or {@code https} URL template supporting per-player {@code {uuid}} and {@code {name}}
 * variables in the path and query.
 *
 * <p>Only {@code http} and {@code https} URLs without user information are accepted. Variables are restricted to the
 * path and query components and are strictly percent-encoded on expansion so that substituted values cannot alter the
 * scheme, host, port or climb path segments. {@link #toString()} returns the redacted form without any query string.
 * Instances are immutable and safe to share across threads.
 *
 * @since 0.1.0
 */
public final class UrlTemplate {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^}]*)}");
    private static final String UUID_VARIABLE = "{uuid}";
    private static final String NAME_VARIABLE = "{name}";
    private static final String UUID_MARKER = "vd-uuid-placeholder";
    private static final String NAME_MARKER = "vd-name-placeholder";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private final String raw;
    private final String scheme;
    private final String host;
    private final int port;
    private final String path;
    private final boolean hasVariables;
    private final String redacted;

    private UrlTemplate(
            String raw, String scheme, String host, int port, String path, boolean hasVariables, String redacted) {
        this.raw = raw;
        this.scheme = scheme;
        this.host = host;
        this.port = port;
        this.path = path;
        this.hasVariables = hasVariables;
        this.redacted = redacted;
    }

    /**
     * Parses and validates a URL template.
     *
     * <p>The template must use the {@code http} or {@code https} scheme, must not contain user information, and may
     * contain {@code {uuid}} and {@code {name}} placeholders only in the path and query components.
     *
     * @param template the raw URL template string
     * @return the validated template
     * @throws NullPointerException if {@code template} is null
     * @throws SourceRefusedException if the template is not a valid {@code http}/{@code https} URL, contains user
     *     information, places a variable outside the path or query, or uses an unknown variable
     * @since 0.1.0
     */
    public static UrlTemplate parse(String template) {
        Objects.requireNonNull(template, "template");
        String scheme = extractScheme(template);
        int authorityEnd = validateAuthority(template, scheme.length() + 3);

        String rest = template.substring(authorityEnd);
        int fragmentIndex = rest.indexOf('#');
        String pathAndQuery = fragmentIndex >= 0 ? rest.substring(0, fragmentIndex) : rest;
        String fragment = fragmentIndex >= 0 ? rest.substring(fragmentIndex) : "";
        validateFragment(fragment);
        boolean hasVariables = validateVariables(pathAndQuery);

        URI parsed = parseSanitizedUri(template, authorityEnd, pathAndQuery, fragment);
        String host = requireValidHost(parsed);
        int port = parsed.getPort();
        String rawPath = extractPath(pathAndQuery);
        String redacted = buildRedacted(scheme, host, port, rawPath);

        return new UrlTemplate(template, scheme, host, port, rawPath, hasVariables, redacted);
    }

    /**
     * Returns the full unredacted template string, including any query string.
     *
     * <p>Callers must never log or display this value to players.
     *
     * @return the raw template string
     * @since 0.1.0
     */
    public String raw() {
        return raw;
    }

    /**
     * Returns the normalised lower-case scheme ({@code "http"} or {@code "https"}).
     *
     * @return the scheme
     * @since 0.1.0
     */
    public String scheme() {
        return scheme;
    }

    /**
     * Returns the normalised lower-case host name.
     *
     * @return the host name
     * @since 0.1.0
     */
    public String host() {
        return host;
    }

    /**
     * Returns the explicit port number, or {@code -1} if no port was specified in the template.
     *
     * @return the explicit port, or {@code -1}
     * @since 0.1.0
     */
    public int port() {
        return port;
    }

    /**
     * Returns the path component with any template variables intact.
     *
     * @return the path component, possibly empty
     * @since 0.1.0
     */
    public String path() {
        return path;
    }

    /**
     * Returns whether this template contains at least one {@code {uuid}} or {@code {name}} variable.
     *
     * @return {@code true} if the template contains player variables
     * @since 0.1.0
     */
    public boolean hasVariables() {
        return hasVariables;
    }

    /**
     * Returns the redacted form of this template containing only scheme, host, optional port and path, with no query
     * string.
     *
     * @return the redacted template string
     * @since 0.1.0
     */
    public String redacted() {
        return redacted;
    }

    /**
     * Expands {@code {uuid}} and {@code {name}} variables for a player using strict percent-encoding.
     *
     * <p>Only ASCII characters {@code A-Z}, {@code a-z}, {@code 0-9}, {@code -} and {@code _} remain unencoded; every
     * other UTF-8 byte (including {@code .}) is encoded as {@code %XX}. After expansion, the resulting URL is parsed
     * again to verify that scheme, host and port match this template.
     *
     * @param playerUuid the unique id of the player
     * @param playerName the name of the player
     * @return the expanded URL string
     * @throws NullPointerException if {@code playerUuid} or {@code playerName} is null
     * @throws SourceRefusedException if the expanded URL is invalid or alters scheme, host or port
     * @since 0.1.0
     */
    public String expand(UUID playerUuid, String playerName) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(playerName, "playerName");

        if (!hasVariables) {
            return raw;
        }

        String encodedUuid = encodeValue(playerUuid.toString());
        String encodedName = encodeValue(playerName);
        String expanded = raw.replace(UUID_VARIABLE, encodedUuid).replace(NAME_VARIABLE, encodedName);

        URI parsed = parseUri(expanded);
        String expandedScheme = parsed.getScheme();
        String expandedHost = parsed.getHost();

        if (expandedScheme == null
                || expandedHost == null
                || parsed.getRawUserInfo() != null
                || !scheme.equalsIgnoreCase(expandedScheme)
                || !host.equalsIgnoreCase(expandedHost)
                || port != parsed.getPort()) {
            throw new SourceRefusedException("url refused: expanded URL changed authority");
        }

        return expanded;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof UrlTemplate that)) {
            return false;
        }

        return raw.equals(that.raw);
    }

    @Override
    public int hashCode() {
        return raw.hashCode();
    }

    /**
     * Returns {@link #redacted()}, never including the query string.
     *
     * @return the redacted template string
     * @since 0.1.0
     */
    @Override
    public String toString() {
        return redacted;
    }

    private static String extractScheme(String template) {
        int schemeSeparator = template.indexOf("://");
        if (schemeSeparator <= 0) {
            throw new SourceRefusedException("url refused: scheme is neither http nor https");
        }

        String scheme = template.substring(0, schemeSeparator).toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new SourceRefusedException("url refused: scheme is neither http nor https");
        }

        return scheme;
    }

    private static int validateAuthority(String template, int authorityStart) {
        int authorityEnd = findAuthorityEnd(template, authorityStart);
        String authority = template.substring(authorityStart, authorityEnd);

        if (authority.isEmpty()) {
            throw new SourceRefusedException("url refused: missing host");
        }
        if (authority.indexOf('@') >= 0) {
            throw new SourceRefusedException("url refused: user information is not allowed");
        }
        if (authority.indexOf('{') >= 0 || authority.indexOf('}') >= 0) {
            throw new SourceRefusedException("url refused: variables are not allowed in host or port");
        }

        return authorityEnd;
    }

    private static void validateFragment(String fragment) {
        if (fragment.indexOf('{') >= 0 || fragment.indexOf('}') >= 0) {
            throw new SourceRefusedException("url refused: variables are not allowed in fragment");
        }
    }

    private static URI parseSanitizedUri(String template, int authorityEnd, String pathAndQuery, String fragment) {
        String sanitized = template.substring(0, authorityEnd)
                + pathAndQuery.replace(UUID_VARIABLE, UUID_MARKER).replace(NAME_VARIABLE, NAME_MARKER)
                + fragment;

        return parseUri(sanitized);
    }

    private static String requireValidHost(URI parsed) {
        String host = parsed.getHost();
        if (host == null || host.isEmpty() || parsed.getRawUserInfo() != null) {
            throw new SourceRefusedException("url refused: not a valid URL");
        }

        return host.toLowerCase(Locale.ROOT);
    }

    private static String extractPath(String pathAndQuery) {
        int queryIndex = pathAndQuery.indexOf('?');
        return queryIndex >= 0 ? pathAndQuery.substring(0, queryIndex) : pathAndQuery;
    }

    private static int findAuthorityEnd(String template, int start) {
        int end = template.length();

        for (int i = start; i < template.length(); i++) {
            char current = template.charAt(i);
            if (current == '/' || current == '?' || current == '#') {
                return i;
            }
        }

        return end;
    }

    private static boolean validateVariables(String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        boolean found = false;

        while (matcher.find()) {
            String name = matcher.group(1);
            if (!name.equals("uuid") && !name.equals("name")) {
                throw new SourceRefusedException("url refused: unknown template variable");
            }
            found = true;
        }

        String stripped = matcher.replaceAll("");
        if (stripped.indexOf('{') >= 0 || stripped.indexOf('}') >= 0) {
            throw new SourceRefusedException("url refused: unmatched template brace");
        }

        return found;
    }

    private static URI parseUri(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException ignored) {
            // S11: URISyntaxException.getMessage() includes the raw input and may leak a query-string token.
            throw new SourceRefusedException("url refused: not a valid URL");
        }
    }

    private static String buildRedacted(String scheme, String host, int port, String path) {
        var builder = new StringBuilder(scheme.length() + 3 + host.length() + path.length() + 8);
        builder.append(scheme).append("://").append(host);

        if (port != -1) {
            builder.append(':').append(port);
        }

        builder.append(path);
        return builder.toString();
    }

    private static String encodeValue(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        var builder = new StringBuilder(bytes.length * 3);

        for (byte current : bytes) {
            int unsigned = Byte.toUnsignedInt(current);
            if (isUnreservedVariableByte(unsigned)) {
                builder.append((char) unsigned);
            } else {
                builder.append('%').append(HEX[unsigned >>> 4]).append(HEX[unsigned & 0x0F]);
            }
        }

        return builder.toString();
    }

    private static boolean isUnreservedVariableByte(int value) {
        return (value >= 'A' && value <= 'Z')
                || (value >= 'a' && value <= 'z')
                || (value >= '0' && value <= '9')
                || value == '-'
                || value == '_';
    }
}
