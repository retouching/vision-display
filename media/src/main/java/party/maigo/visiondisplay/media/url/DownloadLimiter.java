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

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Bounds simultaneous HTTP downloads in total and per normalised host without leaking map entries (S4, P4).
 *
 * <p>Thread-safe: all mutable state ({@code activeTotal}, {@code activePerHost}) is guarded by {@code lock}.
 */
final class DownloadLimiter {
    private final Ticker ticker;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition slotAvailable = lock.newCondition();
    private int activeTotal;
    private final Map<String, Integer> activePerHost = new HashMap<>();

    DownloadLimiter(Ticker ticker) {
        this.ticker = Objects.requireNonNull(ticker, "ticker");
    }

    boolean acquire(String host, int maxTotal, int maxPerHost, long deadlineNanos) throws InterruptedException {
        lock.lock();
        try {
            while (activeTotal >= maxTotal || activePerHost.getOrDefault(host, 0) >= maxPerHost) {
                long remaining = deadlineNanos - ticker.nanos();
                if (remaining <= 0L) {
                    return false;
                }

                long ignored = slotAvailable.awaitNanos(remaining);
            }

            activeTotal++;
            activePerHost.merge(host, 1, Integer::sum);
            return true;
        } finally {
            lock.unlock();
        }
    }

    void release(String host) {
        lock.lock();
        try {
            if (activeTotal > 0) {
                activeTotal--;
            }

            Integer current = activePerHost.get(host);
            if (current != null) {
                if (current <= 1) {
                    activePerHost.remove(host);
                } else {
                    activePerHost.put(host, current - 1);
                }
            }

            slotAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }
}
