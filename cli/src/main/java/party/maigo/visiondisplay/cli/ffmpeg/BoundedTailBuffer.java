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

package party.maigo.visiondisplay.cli.ffmpeg;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fixed-capacity ring buffer retaining the tail of an FFmpeg error stream (S10, P4).
 *
 * <p>Thread-safe: all mutable state ({@code ring}, {@code writePos}, {@code size}) is guarded by {@code lock}.
 */
final class BoundedTailBuffer {
    private final ReentrantLock lock = new ReentrantLock();
    private final byte[] ring;
    private int writePos;
    private int size;

    BoundedTailBuffer(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive: " + capacity);
        }

        this.ring = new byte[capacity];
    }

    void append(byte[] data, int offset, int length) {
        if (length <= 0) {
            return;
        }

        lock.lock();
        try {
            int cap = ring.length;
            int srcOffset = offset;
            int remaining = length;

            if (remaining >= cap) {
                srcOffset = offset + (remaining - cap);
                System.arraycopy(data, srcOffset, ring, 0, cap);
                writePos = 0;
                size = cap;
                return;
            }

            int first = Math.min(remaining, cap - writePos);
            System.arraycopy(data, srcOffset, ring, writePos, first);
            int second = remaining - first;
            if (second > 0) {
                System.arraycopy(data, srcOffset + first, ring, 0, second);
            }

            writePos = (writePos + remaining) % cap;
            size = Math.min(cap, size + remaining);
        } finally {
            lock.unlock();
        }
    }

    String text() {
        lock.lock();
        try {
            if (size == 0) {
                return "";
            }

            byte[] out = new byte[size];
            int start = (writePos - size + ring.length) % ring.length;
            int first = Math.min(size, ring.length - start);
            System.arraycopy(ring, start, out, 0, first);
            int second = size - first;
            if (second > 0) {
                System.arraycopy(ring, 0, out, first, second);
            }

            return new String(out, StandardCharsets.UTF_8).trim();
        } finally {
            lock.unlock();
        }
    }
}
