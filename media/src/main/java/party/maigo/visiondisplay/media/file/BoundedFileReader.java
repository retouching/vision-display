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

package party.maigo.visiondisplay.media.file;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Reads local image files into memory with a strict byte limit and bounded concurrency (P7, P8, P10, S6).
 *
 * <p>Thread-safe: concurrency is bounded by a semaphore of {@link #MAX_FILE_READS} permits.
 */
final class BoundedFileReader {
    /** Maximum concurrent local file reads on virtual threads (P7). */
    static final int MAX_FILE_READS = 4;

    private static final int CHUNK_BYTES = 16 * 1024;
    private static final Duration PERMIT_TIMEOUT = Duration.ofSeconds(10);

    private final Semaphore permits = new Semaphore(MAX_FILE_READS);

    byte[] readBounded(Path file, long maxBytes) {
        Objects.requireNonNull(file, "file");
        if (maxBytes < 1L) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }

        acquirePermit();
        try {
            return readChecked(file, maxBytes);
        } finally {
            permits.release();
        }
    }

    private void acquirePermit() {
        try {
            if (!permits.tryAcquire(PERMIT_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new SourceLoadException("media file load timed out: file reader busy");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("media file load interrupted", interrupted);
        }
    }

    private static byte[] readChecked(Path file, long maxBytes) {
        if (!Files.isRegularFile(file)) {
            throw new SourceRefusedException("media file refused: not a regular file");
        }

        long declaredSize;
        try {
            declaredSize = Files.size(file);
        } catch (IOException failure) {
            throw new SourceLoadException("media file unreadable: " + safeFileName(file), failure);
        }

        if (declaredSize > maxBytes) {
            throw new SourceRefusedException("media file refused: size " + declaredSize + " exceeds limit " + maxBytes);
        }

        return streamUpTo(file, declaredSize, maxBytes);
    }

    private static byte[] streamUpTo(Path file, long declaredSize, long maxBytes) {
        int initialCapacity = (int) Math.min(Math.max(declaredSize, 256L), CHUNK_BYTES);
        var out = new ByteArrayOutputStream(initialCapacity);
        byte[] buffer = new byte[CHUNK_BYTES];
        long total = 0L;

        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new SourceRefusedException("media file refused: size exceeds limit " + maxBytes);
                }

                out.write(buffer, 0, read);
            }
        } catch (IOException failure) {
            throw new SourceLoadException("media file unreadable: " + safeFileName(file), failure);
        }

        return out.toByteArray();
    }

    private static String safeFileName(Path file) {
        Path name = file.getFileName();
        if (name == null) {
            return "<unknown>";
        }

        return stripControlChars(name.toString());
    }

    private static String stripControlChars(String value) {
        var clean = new StringBuilder(value.length());

        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!Character.isISOControl(ch)) {
                clean.append(ch);
            }
        }

        return clean.toString();
    }
}
