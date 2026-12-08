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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

final class UrlTemplateTest {
    private static final UUID PLAYER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String SECRET = "super-secret-api-token";

    @Test
    void parsesHttpAndHttpsTemplatesWithVariablesInPathAndQuery() {
        var template = UrlTemplate.parse("HTTPS://CDN.Example.COM:8443/avatars/{uuid}/{name}.png?key=" + SECRET);

        assertThat(template.scheme()).isEqualTo("https");
        assertThat(template.host()).isEqualTo("cdn.example.com");
        assertThat(template.port()).isEqualTo(8443);
        assertThat(template.path()).isEqualTo("/avatars/{uuid}/{name}.png");
        assertThat(template.hasVariables()).isTrue();
        assertThat(template.redacted()).isEqualTo("https://cdn.example.com:8443/avatars/{uuid}/{name}.png");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "file:///etc/passwd",
                "ftp://example.com/image.png",
                "javascript:alert(1)",
                "https://user:pass@example.com/image.png",
                "https://user@example.com/image.png",
                "",
                "   ",
                "not a url",
                "https://example.com/path/{unknown}.png"
            })
    void refusesDisallowedSchemesUserInfoAndMalformedUrls(String raw) {
        assertThatThrownBy(() -> UrlTemplate.parse(raw)).isInstanceOf(SourceRefusedException.class);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://{name}.example.com/image.png",
                "https://example.com:{name}/image.png",
                "{name}://example.com/image.png",
                "https://{uuid}@example.com/image.png"
            })
    void refusesATemplateWithAVariableInTheHost(String raw) {
        assertThatThrownBy(() -> UrlTemplate.parse(raw)).isInstanceOf(SourceRefusedException.class);
    }

    @Test
    void encodesADotOnlyValue() {
        var template = UrlTemplate.parse("https://cdn.example.com/u/{name}/avatar.png?who={name}");

        String expanded = template.expand(PLAYER, "..");

        assertThat(expanded).isEqualTo("https://cdn.example.com/u/%2E%2E/avatar.png?who=%2E%2E");
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
    void preservesSchemeHostAndPortAfterExpansion(long seed) {
        var random = new SplittableRandom(seed);
        var template = UrlTemplate.parse("https://cdn.example.com:8443/u/{name}/{uuid}.png?q={name}");
        String hostile = randomHostileValue(random);

        String expanded = template.expand(PLAYER, hostile);
        URI parsed = URI.create(expanded);

        assertThat(parsed.getScheme()).isEqualTo("https");
        assertThat(parsed.getHost()).isEqualTo("cdn.example.com");
        assertThat(parsed.getPort()).isEqualTo(8443);
        assertThat(parsed.getRawUserInfo()).isNull();
    }

    @ParameterizedTest
    @MethodSource("urlCarryingRepresentations")
    void neverPrintsTheQueryStringOfAUrl(String representation) {
        assertThat(representation).doesNotContain(SECRET);
    }

    @Test
    void dropsCauseAndQueryStringWhenInvalidUrlFailsToParse() {
        assertThatThrownBy(() -> UrlTemplate.parse("https://example.com/bad path?token=" + SECRET))
                .isInstanceOf(SourceRefusedException.class)
                .hasNoCause()
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain(SECRET));
    }

    private static Stream<String> urlCarryingRepresentations() {
        var template = UrlTemplate.parse("https://cdn.example.com/screen/{name}.png?token=" + SECRET);
        var urlSource = ContentSource.url(template, Duration.ofSeconds(30), RenderOptions.defaults());
        var geometry = new ScreenGeometry(PLAYER, 0, 64, 0, ScreenFacing.NORTH, 2, 2);
        var spec =
                ScreenSpec.builder("lobby", geometry).initialSource(urlSource).build();
        var event = new ScreenSourceChangeEvent(true, "lobby", PLAYER, urlSource);

        return Stream.of(template.toString(), urlSource.toString(), spec.toString(), event.toString());
    }

    private static String randomHostileValue(SplittableRandom random) {
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789-_.@:/?#&%=+\\ \u00e9";
        int length = 1 + random.nextInt(32);
        var builder = new StringBuilder(length);

        for (int i = 0; i < length; i++) {
            builder.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }

        return builder.toString();
    }
}
