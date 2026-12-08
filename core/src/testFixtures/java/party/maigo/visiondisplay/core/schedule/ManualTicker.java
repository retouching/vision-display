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

package party.maigo.visiondisplay.core.schedule;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** A ticker whose time a test moves by hand. */
public final class ManualTicker implements Ticker {
    private final AtomicLong nanos = new AtomicLong();

    /** Creates a ticker starting at {@code 0} nanoseconds. */
    public ManualTicker() {}

    /**
     * Creates a ticker starting at {@code initialNanos}.
     *
     * @param initialNanos the initial timestamp in nanoseconds
     */
    public ManualTicker(long initialNanos) {
        this.nanos.set(initialNanos);
    }

    @Override
    public long nanos() {
        return nanos.get();
    }

    /**
     * Moves the time forward by {@code duration}.
     *
     * @param duration the non-negative duration that passes
     * @throws IllegalArgumentException if {@code duration} is negative
     */
    public void advance(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative: " + duration);
        }

        nanos.addAndGet(duration.toNanos());
    }

    /**
     * Moves the time forward by {@code deltaNanos}.
     *
     * @param deltaNanos the non-negative nanoseconds that pass
     * @throws IllegalArgumentException if {@code deltaNanos} is negative
     */
    public void advanceNanos(long deltaNanos) {
        if (deltaNanos < 0L) {
            throw new IllegalArgumentException("deltaNanos must not be negative: " + deltaNanos);
        }

        nanos.addAndGet(deltaNanos);
    }
}
