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

package party.maigo.visiondisplay.core.engine;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Unified thread-safe byte budget enforcing {@code limits.max-total-memory} across engine canvases, decoded image
 * caches, decoded animations and URL caches (S17).
 *
 * <p>Uses lock-free CAS updates on an {@link AtomicLong}.
 */
public final class MemoryBudget {
    private final long limitBytes;
    private final AtomicLong usedBytes = new AtomicLong();

    /**
     * Creates a memory budget bounded by {@code limitBytes}.
     *
     * @param limitBytes maximum total bytes allowed ({@code >= 1})
     */
    public MemoryBudget(long limitBytes) {
        if (limitBytes < 1L) {
            throw new IllegalArgumentException("limitBytes must be positive: " + limitBytes);
        }

        this.limitBytes = limitBytes;
    }

    /**
     * Attempts to acquire {@code bytes} from this budget without throwing.
     *
     * @param bytes non-negative byte count to acquire
     * @return {@code true} if the bytes were acquired, {@code false} if acquiring would exceed {@link #limitBytes()}
     */
    public boolean tryAcquire(long bytes) {
        if (bytes <= 0L) {
            return true;
        }

        while (true) {
            long current = usedBytes.get();
            long next;
            try {
                next = Math.addExact(current, bytes);
            } catch (ArithmeticException overflow) {
                return false;
            }

            if (next > limitBytes) {
                return false;
            }

            if (usedBytes.compareAndSet(current, next)) {
                return true;
            }
        }
    }

    /**
     * Acquires {@code bytes} from this budget, throwing {@link SourceRefusedException} if the limit would be exceeded.
     *
     * @param bytes non-negative byte count to acquire
     * @param reason prefix describing the allocation being refused
     * @throws SourceRefusedException if acquiring {@code bytes} exceeds {@link #limitBytes()}
     */
    public void acquireOrThrow(long bytes, String reason) {
        Objects.requireNonNull(reason, "reason");

        if (!tryAcquire(bytes)) {
            throw new SourceRefusedException(reason + ": total memory budget exceeded (" + usedBytes.get() + " + "
                    + bytes + " > " + limitBytes + ")");
        }
    }

    /**
     * Releases {@code bytes} previously acquired from this budget.
     *
     * @param bytes non-negative byte count to release
     */
    public void release(long bytes) {
        if (bytes <= 0L) {
            return;
        }

        usedBytes.updateAndGet(current -> Math.max(0L, current - bytes));
    }

    /**
     * Returns the number of bytes currently acquired.
     *
     * @return current acquired byte count
     */
    public long usedBytes() {
        return usedBytes.get();
    }

    /**
     * Returns the maximum byte limit of this budget.
     *
     * @return maximum byte limit
     */
    public long limitBytes() {
        return limitBytes;
    }
}
