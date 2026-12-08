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

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Four-state lock-free scheduler guaranteeing that a {@link ContentGroup} runs on at most one thread at a time and is
 * queued at most once in the broadcast pool (P6).
 */
final class GroupTurn implements Runnable {
    private static final int IDLE = 0;
    private static final int QUEUED = 1;
    private static final int RUNNING = 2;
    private static final int RUNNING_AGAIN = 3;

    private final AtomicInteger state = new AtomicInteger(IDLE);
    private final Executor broadcast;
    private final ContentGroup group;
    private final Ticker ticker;

    GroupTurn(Executor broadcast, ContentGroup group, Ticker ticker) {
        this.broadcast = Objects.requireNonNull(broadcast, "broadcast");
        this.group = Objects.requireNonNull(group, "group");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
    }

    void schedule() {
        while (true) {
            int current = state.get();

            if (current == QUEUED || current == RUNNING_AGAIN) {
                return;
            }

            int next = current == IDLE ? QUEUED : RUNNING_AGAIN;

            if (state.compareAndSet(current, next)) {
                if (next == QUEUED) {
                    executeOrReset();
                }

                return;
            }
        }
    }

    @Override
    public void run() {
        state.set(RUNNING);

        try {
            group.turn(ticker.nanos());
        } catch (RuntimeException failure) {
            group.fail(failure);
        } finally {
            if (!state.compareAndSet(RUNNING, IDLE)) {
                state.set(QUEUED);
                executeOrReset();
            }
        }
    }

    private void executeOrReset() {
        try {
            broadcast.execute(this);
        } catch (RejectedExecutionException rejected) {
            state.set(IDLE);
        }
    }
}
