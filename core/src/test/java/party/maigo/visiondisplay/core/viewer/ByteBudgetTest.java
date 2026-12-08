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

package party.maigo.visiondisplay.core.viewer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.schedule.ManualTicker;

final class ByteBudgetTest {
    @Test
    void enforcesCapacityOfAtLeastOneWholeMapPacket() {
        var ticker = new ManualTicker();
        var budget = new ByteBudget(1_000L, ticker.nanos());
        int fullMapCost = Canvas.MAP_BYTES + ByteBudget.MAP_PACKET_OVERHEAD;

        boolean taken = budget.tryTake(fullMapCost, ticker.nanos());

        assertThat(taken).isTrue();
        assertThat(budget.available()).isZero();
    }

    @Test
    void refillsOverTimeWithoutExceedingCapacity() {
        var ticker = new ManualTicker();
        var budget = new ByteBudget(20_000L, ticker.nanos());
        assertThat(budget.tryTake(15_000, ticker.nanos())).isTrue();

        ticker.advance(Duration.ofMillis(500));
        boolean fitsAfterHalfSecond = budget.tryTake(15_000, ticker.nanos());
        ticker.advance(Duration.ofMinutes(2));

        assertThat(fitsAfterHalfSecond).isTrue();
        assertThat(budget.tryTake(20_000, ticker.nanos())).isTrue();
        assertThat(budget.tryTake(1, ticker.nanos())).isFalse();
    }

    @Test
    void refundsTakenBytesUpToCapacity() {
        var ticker = new ManualTicker();
        var budget = new ByteBudget(20_000L, ticker.nanos());
        assertThat(budget.tryTake(12_000, ticker.nanos())).isTrue();

        budget.refund(12_000);

        assertThat(budget.available()).isEqualTo(20_000L);
    }

    @Test
    void globalBudgetSharesTokensAndRefills() {
        var ticker = new ManualTicker();
        var global = new GlobalByteBudget(30_000L, ticker.nanos());

        assertThat(global.tryTake(20_000, ticker.nanos())).isTrue();
        assertThat(global.tryTake(15_000, ticker.nanos())).isFalse();

        ticker.advance(Duration.ofMillis(500));

        assertThat(global.tryTake(20_000, ticker.nanos())).isTrue();
    }
}
