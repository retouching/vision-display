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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Manages one running FFmpeg process: closes stdin immediately, drains stderr into a bounded tail buffer on a named
 * virtual thread, reads raw RGB24 frames with a bounded timeout and destroys the process cleanly on failure or close
 * (S10, P8).
 *
 * <p>{@link #readFrame(byte[])} and {@link #awaitSuccess(Duration)} are confined to the single encoding thread;
 * {@link #close()} is thread-safe (guarded by {@code closed}) so a JVM shutdown hook may terminate the process
 * concurrently.
 */
public final class FfmpegSession implements AutoCloseable {
    private static final int STDERR_TAIL_BYTES = 64 * 1024;
    private static final int STDERR_READ_CHUNK = 4096;
    private static final long DESTROY_GRACE_MILLIS = 200L;
    private static final long EXECUTOR_SHUTDOWN_MILLIS = 500L;

    private final Process process;
    private final ExecutorService ioExecutor;
    private final BoundedTailBuffer stderrBuffer;
    private final Future<?> stderrTask;
    private final Duration readTimeout;
    private final AtomicBoolean closed = new AtomicBoolean();

    private FfmpegSession(
            Process process,
            ExecutorService ioExecutor,
            BoundedTailBuffer stderrBuffer,
            Future<?> stderrTask,
            Duration readTimeout) {
        this.process = process;
        this.ioExecutor = ioExecutor;
        this.stderrBuffer = stderrBuffer;
        this.stderrTask = stderrTask;
        this.readTimeout = readTimeout;
    }

    /**
     * Production process starter invoking {@link ProcessBuilder} directly without a shell (L7, S10).
     *
     * @param command immutable argument list
     * @return the started OS process
     */
    public static Process startProcess(List<String> command) {
        Objects.requireNonNull(command, "command");

        try {
            return new ProcessBuilder(command).start();
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to start FFmpeg process", failure);
        }
    }

    /**
     * Starts an FFmpeg session using {@code processStarter}.
     *
     * @param command immutable argument list built by {@link FfmpegCommandBuilder}
     * @param processStarter function that launches a {@link Process} from {@code command}
     * @param readTimeout maximum time to wait for a single raw frame
     * @return active session
     */
    public static FfmpegSession start(
            List<String> command, Function<List<String>, Process> processStarter, Duration readTimeout) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(processStarter, "processStarter");
        Objects.requireNonNull(readTimeout, "readTimeout");

        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("readTimeout must be positive: " + readTimeout);
        }

        Process process;
        try {
            process = processStarter.apply(command);
        } catch (UncheckedIOException failure) {
            throw new FfmpegException("ffmpeg failed to start", failure);
        }

        closeStdinQuietly(process);

        ExecutorService executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("vd-cli-ffmpeg-", 0).factory());
        var stderrBuffer = new BoundedTailBuffer(STDERR_TAIL_BYTES);
        Future<?> stderrTask = executor.submit(() -> drainStderr(process.getErrorStream(), stderrBuffer));

        return new FfmpegSession(process, executor, stderrBuffer, stderrTask, readTimeout);
    }

    /**
     * Reads one full raw RGB24 frame into {@code frameBuffer} within the configured timeout (S10, P8).
     *
     * @param frameBuffer destination buffer sized {@code width * height * 3}
     * @return {@code true} if a full frame was read, {@code false} on clean end-of-stream before any byte of the frame
     * @throws FfmpegException if the stream is truncated mid-frame, stalls past the timeout or fails with I/O error
     */
    public boolean readFrame(byte[] frameBuffer) {
        Objects.requireNonNull(frameBuffer, "frameBuffer");
        if (closed.get()) {
            throw new IllegalStateException("ffmpeg session is closed");
        }
        if (frameBuffer.length == 0) {
            throw new IllegalArgumentException("frameBuffer must not be empty");
        }

        Future<Integer> readTask = ioExecutor.submit(() -> readFully(process.getInputStream(), frameBuffer));
        int bytesRead;

        try {
            bytesRead = readTask.get(readTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException timedOut) {
            readTask.cancel(true);
            terminateProcess();
            throw new FfmpegException("ffmpeg timed out waiting for frame data after " + readTimeout, timedOut);
        } catch (InterruptedException interrupted) {
            readTask.cancel(true);
            terminateProcess();
            Thread.currentThread().interrupt();
            throw new FfmpegException("ffmpeg frame read interrupted", interrupted);
        } catch (ExecutionException failed) {
            terminateProcess();
            Throwable cause = failed.getCause();
            throw new FfmpegException("ffmpeg frame read failed", cause != null ? cause : failed);
        }

        if (bytesRead == 0) {
            return false;
        }
        if (bytesRead < frameBuffer.length) {
            terminateProcess();
            throw new FfmpegException("ffmpeg output truncated in the middle of a frame: read "
                    + bytesRead
                    + " of "
                    + frameBuffer.length
                    + " bytes");
        }

        return true;
    }

    /**
     * Waits for FFmpeg to exit within {@code exitTimeout} and verifies exit code {@code 0}.
     *
     * @param exitTimeout maximum wait duration
     * @throws FfmpegException if FFmpeg does not exit in time or exits with a non-zero code
     */
    public void awaitSuccess(Duration exitTimeout) {
        Objects.requireNonNull(exitTimeout, "exitTimeout");

        boolean exited;
        try {
            exited = process.waitFor(exitTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            terminateProcess();
            Thread.currentThread().interrupt();
            throw new FfmpegException("interrupted while waiting for FFmpeg to exit", interrupted);
        }

        if (!exited) {
            terminateProcess();
            throw new FfmpegException("ffmpeg did not exit within " + exitTimeout);
        }

        awaitStderrQuietly();

        int exitCode = process.exitValue();
        if (exitCode != 0) {
            String details = stderrBuffer.text();
            String suffix = details.isEmpty() ? "" : ": " + details;
            throw new FfmpegException("ffmpeg exited with code " + exitCode + suffix);
        }
    }

    String stderrTail() {
        return stderrBuffer.text();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        terminateProcess();
        stopExecutor();
    }

    private void terminateProcess() {
        if (!process.isAlive()) {
            return;
        }

        process.destroy();
        try {
            if (!process.waitFor(DESTROY_GRACE_MILLIS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private void awaitStderrQuietly() {
        try {
            stderrTask.get(DESTROY_GRACE_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException ignored) {
            // Best effort drain before reporting exit status.
        }
    }

    private void stopExecutor() {
        ioExecutor.shutdownNow();
        try {
            ioExecutor.awaitTermination(EXECUTOR_SHUTDOWN_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static int readFully(InputStream in, byte[] dest) throws IOException {
        int total = 0;

        while (total < dest.length) {
            int read = in.read(dest, total, dest.length - total);
            if (read < 0) {
                break;
            }
            total += read;
        }

        return total;
    }

    private static void drainStderr(InputStream err, BoundedTailBuffer buffer) {
        byte[] chunk = new byte[STDERR_READ_CHUNK];

        try (InputStream stream = err) {
            int read;
            while ((read = stream.read(chunk)) >= 0) {
                buffer.append(chunk, 0, read);
            }
        } catch (IOException ignored) {
            // Stream closes when process exits or is destroyed.
        }
    }

    private static void closeStdinQuietly(Process process) {
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
            // Process may already have exited.
        }
    }
}
