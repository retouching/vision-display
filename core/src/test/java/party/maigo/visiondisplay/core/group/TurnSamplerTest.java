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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class TurnSamplerTest {
    @Test
    void returnsEmptySummaryWhenNoSamplesWereRecorded() {
        var sampler = new TurnSampler();

        TurnSampler.TurnSummary summary = sampler.snapshot();

        assertThat(summary).isEqualTo(TurnSampler.TurnSummary.EMPTY);
        assertThat(summary.sampleCount()).isZero();
        assertThat(summary.medianNanos()).isZero();
        assertThat(summary.p99Nanos()).isZero();
    }

    @Test
    void computesExactMedianAndP99ForSingleSample() {
        var sampler = new TurnSampler();
        sampler.record(42_000L);

        TurnSampler.TurnSummary summary = sampler.snapshot();

        assertThat(summary.sampleCount()).isEqualTo(1);
        assertThat(summary.medianNanos()).isEqualTo(42_000L);
        assertThat(summary.p99Nanos()).isEqualTo(42_000L);
    }

    @Test
    void computesExactMedianAndP99FromUnsortedSamples() {
        var sampler = new TurnSampler();

        for (int i = 100; i >= 1; i--) {
            sampler.record(i * 1_000L);
        }

        TurnSampler.TurnSummary summary = sampler.snapshot();

        assertThat(summary.sampleCount()).isEqualTo(100);
        assertThat(summary.medianNanos()).isEqualTo(50_000L);
        assertThat(summary.p99Nanos()).isEqualTo(99_000L);
    }

    @Test
    void clampsNegativeDurationsToZero() {
        var sampler = new TurnSampler();
        sampler.record(-500L);

        TurnSampler.TurnSummary summary = sampler.snapshot();

        assertThat(summary.sampleCount()).isEqualTo(1);
        assertThat(summary.medianNanos()).isZero();
        assertThat(summary.p99Nanos()).isZero();
    }

    @Test
    void ignoresSamplesBeyondMaximumCapacity() {
        var sampler = new TurnSampler();

        for (int i = 0; i < TurnSampler.MAX_SAMPLES; i++) {
            sampler.record(10_000L);
        }

        for (int i = 0; i < 500; i++) {
            sampler.record(999_999_999L);
        }

        TurnSampler.TurnSummary summary = sampler.snapshot();

        assertThat(summary.sampleCount()).isEqualTo(TurnSampler.MAX_SAMPLES);
        assertThat(summary.medianNanos()).isEqualTo(10_000L);
        assertThat(summary.p99Nanos()).isEqualTo(10_000L);
    }
}
