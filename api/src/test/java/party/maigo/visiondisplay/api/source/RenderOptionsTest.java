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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class RenderOptionsTest {
    @Test
    void providesExpectedDefaults() {
        RenderOptions options = RenderOptions.defaults();

        assertThat(options.fitMode()).isEqualTo(FitMode.FIT);
        assertThat(options.ditherMode()).isEqualTo(DitherMode.BAYER);
        assertThat(options.alphaThreshold()).isEqualTo(128);
    }

    @Test
    void buildsWithCustomOptions() {
        RenderOptions options = RenderOptions.builder()
                .fitMode(FitMode.FILL)
                .ditherMode(DitherMode.FLOYD_STEINBERG)
                .alphaThreshold(0)
                .build();

        assertThat(options.fitMode()).isEqualTo(FitMode.FILL);
        assertThat(options.ditherMode()).isEqualTo(DitherMode.FLOYD_STEINBERG);
        assertThat(options.alphaThreshold()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 256, 1000})
    void refusesAlphaThresholdOutsideByteRange(int threshold) {
        assertThatThrownBy(() -> RenderOptions.builder().alphaThreshold(threshold))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void comparesEqualOptionsByValue() {
        RenderOptions first = RenderOptions.builder()
                .fitMode(FitMode.STRETCH)
                .alphaThreshold(255)
                .build();
        RenderOptions second = RenderOptions.builder()
                .fitMode(FitMode.STRETCH)
                .alphaThreshold(255)
                .build();

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }
}
