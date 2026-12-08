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

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.core.schedule.Cancellable;

final class RefreshTimerTest {
    private static final System.Logger NOOP_LOGGER = new System.Logger() {
        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(
                Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {}

        @Override
        public void log(
                Level level, @Nullable ResourceBundle bundle, @Nullable String format, @Nullable Object... params) {}
    };

    @Test
    void firesDueTaskCancelsPendingTaskAndEnforcesCapacityBound() throws InterruptedException {
        var timer = new RefreshTimer(Runnable::run, System::nanoTime, NOOP_LOGGER, 2);
        var ran = new CountDownLatch(1);
        var cancelledRan = new AtomicInteger();
        var overflowRan = new AtomicInteger();

        try {
            Cancellable cancelled = timer.schedule(cancelledRan::incrementAndGet, Duration.ofSeconds(10));
            Cancellable kept = timer.schedule(ran::countDown, Duration.ofMillis(20));

            // Queue is full (capacity 2): third task is dropped without throwing.
            timer.schedule(overflowRan::incrementAndGet, Duration.ofMillis(1));
            cancelled.cancel();

            assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(cancelledRan.get()).isZero();
            assertThat(overflowRan.get()).isZero();
            kept.cancel();
        } finally {
            timer.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }
}
