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

import org.junit.jupiter.api.Test;

final class ScreenStatsTest {
    @Test
    void buildsWithZeroDefaults() {
        ScreenStats stats = ScreenStats.builder().build();

        assertThat(stats.activeViewers()).isZero();
        assertThat(stats.pausedViewers()).isZero();
        assertThat(stats.contentGroups()).isZero();
        assertThat(stats.framesSent()).isZero();
        assertThat(stats.bytesSent()).isZero();
        assertThat(stats.framesDropped()).isZero();
        assertThat(stats.framesPerSecond()).isZero();
    }

    @Test
    void buildsWithConfiguredCounters() {
        ScreenStats stats = ScreenStats.builder()
                .activeViewers(12)
                .pausedViewers(3)
                .contentGroups(2)
                .framesSent(400)
                .bytesSent(1_048_576)
                .framesDropped(5)
                .framesPerSecond(19.5)
                .build();

        assertThat(stats.activeViewers()).isEqualTo(12);
        assertThat(stats.pausedViewers()).isEqualTo(3);
        assertThat(stats.contentGroups()).isEqualTo(2);
        assertThat(stats.framesSent()).isEqualTo(400);
        assertThat(stats.bytesSent()).isEqualTo(1_048_576);
        assertThat(stats.framesDropped()).isEqualTo(5);
        assertThat(stats.framesPerSecond()).isEqualTo(19.5);
    }

    @Test
    void refusesNegativeOrNonFiniteMeasures() {
        assertThatThrownBy(() -> ScreenStats.builder().activeViewers(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().pausedViewers(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().contentGroups(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().framesSent(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().bytesSent(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().framesDropped(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().framesPerSecond(-0.1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().framesPerSecond(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenStats.builder().framesPerSecond(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
