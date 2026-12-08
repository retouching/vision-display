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

package party.maigo.visiondisplay.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlTemplate;

final class ScreenSpecTest {
    private static final ScreenGeometry GEOMETRY = new ScreenGeometry(
            UUID.fromString("12345678-1234-1234-1234-123456789abc"), 0, 64, 0, ScreenFacing.NORTH, 4, 3);

    @Test
    void buildsWithDefaultDistancesAndNoInitialSource() {
        ScreenSpec spec = ScreenSpec.builder("Lobby_1", GEOMETRY).build();

        assertThat(spec.id()).isEqualTo("Lobby_1");
        assertThat(spec.geometry()).isEqualTo(GEOMETRY);
        assertThat(spec.viewDistance()).isEqualTo(64);
        assertThat(spec.updateDistance()).isEqualTo(48);
        assertThat(spec.initialSource()).isEmpty();
    }

    @Test
    void clampsDefaultUpdateDistanceWhenViewDistanceIsSmaller() {
        ScreenSpec spec = ScreenSpec.builder("close", GEOMETRY).viewDistance(24).build();

        assertThat(spec.viewDistance()).isEqualTo(24);
        assertThat(spec.updateDistance()).isEqualTo(24);
    }

    @Test
    void buildsWithExplicitDistancesAndInitialSource() {
        ContentSource source = ContentSource.image(Path.of("banner.png"), RenderOptions.defaults());

        ScreenSpec spec = ScreenSpec.builder("main-screen", GEOMETRY)
                .viewDistance(96)
                .updateDistance(64)
                .initialSource(source)
                .build();

        assertThat(spec.viewDistance()).isEqualTo(96);
        assertThat(spec.updateDistance()).isEqualTo(64);
        assertThat(spec.initialSource()).contains(source);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "Lobby", "screen_1", "a-Z_09", "12345678901234567890123456789012"})
    void acceptsValidScreenIds(String id) {
        ScreenSpec spec = ScreenSpec.builder(id, GEOMETRY).build();

        assertThat(spec.id()).isEqualTo(id);
        assertThat(ScreenSpec.isValidId(id)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "lobby 1", "lobby.1", "a/b", "café", "123456789012345678901234567890123"})
    void refusesInvalidScreenIds(String id) {
        assertThat(ScreenSpec.isValidId(id)).isFalse();
        assertThatThrownBy(() -> ScreenSpec.builder(id, GEOMETRY)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesUpdateDistanceGreaterThanViewDistance() {
        assertThatThrownBy(() -> ScreenSpec.builder("lobby", GEOMETRY)
                        .viewDistance(32)
                        .updateDistance(40)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesNonPositiveDistances() {
        assertThatThrownBy(() -> ScreenSpec.builder("lobby", GEOMETRY).viewDistance(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenSpec.builder("lobby", GEOMETRY).updateDistance(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void comparesEqualSpecsByValue() {
        ScreenSpec first = ScreenSpec.builder("lobby", GEOMETRY)
                .viewDistance(48)
                .updateDistance(32)
                .build();
        ScreenSpec second = ScreenSpec.builder("lobby", GEOMETRY)
                .viewDistance(48)
                .updateDistance(32)
                .build();

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    void redactsUrlSourceQueryStringInToString() {
        var template = UrlTemplate.parse("https://cdn.example.com/screen.png?token=secret-value");
        ScreenSpec spec = ScreenSpec.builder("lobby", GEOMETRY)
                .initialSource(ContentSource.url(template, RenderOptions.defaults()))
                .build();

        assertThat(spec.toString()).doesNotContain("secret-value").contains("https://cdn.example.com/screen.png");
    }
}
