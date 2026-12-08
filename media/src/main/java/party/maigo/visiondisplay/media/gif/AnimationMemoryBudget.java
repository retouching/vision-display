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

package party.maigo.visiondisplay.media.gif;

import java.util.concurrent.atomic.AtomicLong;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Shared thread-safe byte budget accounting for all decoded animations in memory (S17).
 *
 * <p>Uses lock-free CAS updates on an {@link AtomicLong}.
 */
public final class AnimationMemoryBudget {
    private final long maxBytes;
    private final AtomicLong usedBytes = new AtomicLong();

    /**
     * Creates a budget bounded by {@code maxBytes}.
     *
     * @param maxBytes maximum total bytes allowed across all decoded animations ({@code >= 1})
     */
    public AnimationMemoryBudget(long maxBytes) {
        if (maxBytes < 1L) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }

        this.maxBytes = maxBytes;
    }

    /**
     * Attempts to reserve {@code bytes} from the shared budget, throwing {@link SourceRefusedException} if the budget
     * would be exceeded.
     *
     * @param bytes non-negative byte count to reserve
     * @throws SourceRefusedException if reserving {@code bytes} exceeds {@code maxBytes}
     */
    public void reserve(long bytes) {
        if (bytes <= 0L) {
            return;
        }

        while (true) {
            long current = usedBytes.get();
            long next;
            try {
                next = Math.addExact(current, bytes);
            } catch (ArithmeticException overflow) {
                throw new SourceRefusedException("animation refused: total memory budget exceeded");
            }

            if (next > maxBytes) {
                throw new SourceRefusedException(
                        "animation refused: total memory budget exceeded (" + next + " > " + maxBytes + ")");
            }

            if (usedBytes.compareAndSet(current, next)) {
                return;
            }
        }
    }

    /**
     * Releases {@code bytes} previously reserved from this budget.
     *
     * @param bytes non-negative byte count to release
     */
    public void release(long bytes) {
        if (bytes <= 0L) {
            return;
        }

        usedBytes.addAndGet(-bytes);
    }

    /**
     * Returns the current reserved byte count.
     *
     * @return bytes currently reserved
     */
    public long usedBytes() {
        return usedBytes.get();
    }
}
