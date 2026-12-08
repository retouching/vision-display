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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

final class FfmpegSessionTest {
    @Test
    void streamsCompleteFramesAndAwaitsZeroExit() {
        byte[] frame1 = {1, 2, 3, 4, 5, 6};
        byte[] frame2 = {7, 8, 9, 10, 11, 12};
        byte[] combined = new byte[12];
        System.arraycopy(frame1, 0, combined, 0, 6);
        System.arraycopy(frame2, 0, combined, 6, 6);
        var process = new ScriptedProcess(new ByteArrayInputStream(combined), new ByteArrayInputStream(new byte[0]), 0);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofSeconds(1))) {
            byte[] buf = new byte[6];
            assertThat(session.readFrame(buf)).isTrue();
            assertThat(buf).containsExactly(frame1);
            assertThat(session.readFrame(buf)).isTrue();
            assertThat(buf).containsExactly(frame2);
            assertThat(session.readFrame(buf)).isFalse();
            session.awaitSuccess(Duration.ofSeconds(1));
        }

        assertThat(process.stdinClosed.get()).isTrue();
    }

    @Test
    void failsWithStderrTailWhenProcessExitsNonZero() {
        byte[] errBytes = "invalid input stream\n".getBytes(StandardCharsets.UTF_8);
        var process = new ScriptedProcess(new ByteArrayInputStream(new byte[0]), new ByteArrayInputStream(errBytes), 1);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofSeconds(1))) {
            byte[] buf = new byte[6];
            assertThat(session.readFrame(buf)).isFalse();

            assertThatThrownBy(() -> session.awaitSuccess(Duration.ofSeconds(1)))
                    .isInstanceOf(FfmpegException.class)
                    .hasMessageContaining("code 1")
                    .hasMessageContaining("invalid input stream");
        }
    }

    @Test
    void failsWhenStdoutClosesMidFrame() {
        var process = new ScriptedProcess(
                new ByteArrayInputStream(new byte[] {1, 2, 3}), new ByteArrayInputStream(new byte[0]), 0);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofSeconds(1))) {
            byte[] buf = new byte[6];

            assertThatThrownBy(() -> session.readFrame(buf))
                    .isInstanceOf(FfmpegException.class)
                    .hasMessageContaining("truncated");
        }
    }

    @Test
    void timesOutAndDestroysStalledProcess() {
        var releaseLatch = new CountDownLatch(1);
        InputStream stalledStdout = new InputStream() {
            @Override
            public int read() throws IOException {
                awaitRelease();
                return -1;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                awaitRelease();
                return -1;
            }

            private void awaitRelease() {
                try {
                    releaseLatch.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        var process = new ScriptedProcess(stalledStdout, new ByteArrayInputStream(new byte[0]), 0);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofMillis(80))) {
            byte[] buf = new byte[6];

            assertThatThrownBy(() -> session.readFrame(buf))
                    .isInstanceOf(FfmpegException.class)
                    .hasMessageContaining("timed out");
            assertThat(process.destroyed.get()).isTrue();
        } finally {
            releaseLatch.countDown();
        }
    }

    @Test
    void retainsBoundedTailWhenStderrExceedsCapacity() {
        var buffer = new BoundedTailBuffer(16);
        buffer.append("0123456789".getBytes(StandardCharsets.UTF_8), 0, 10);
        buffer.append("abcdefghijkl".getBytes(StandardCharsets.UTF_8), 0, 12);

        assertThat(buffer.text()).isEqualTo("6789abcdefghijkl");

        byte[] large = new byte[70 * 1024];
        Arrays.fill(large, (byte) 'a');
        byte[] marker = "TAIL_END".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(marker, 0, large, large.length - marker.length, marker.length);

        var process = new ScriptedProcess(new ByteArrayInputStream(new byte[0]), new ByteArrayInputStream(large), 1);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofSeconds(1))) {
            assertThatThrownBy(() -> session.awaitSuccess(Duration.ofSeconds(1)))
                    .isInstanceOf(FfmpegException.class)
                    .hasMessageContaining("TAIL_END");
            assertThat(session.stderrTail().length()).isLessThanOrEqualTo(64 * 1024);
        }
    }

    @Test
    void failsAndDestroysProcessWhenAwaitSuccessTimesOut() {
        var process = new ScriptedProcess(
                new ByteArrayInputStream(new byte[0]), new ByteArrayInputStream(new byte[0]), 0, false);

        try (FfmpegSession session =
                FfmpegSession.start(List.of("/usr/bin/ffmpeg"), cmd -> process, Duration.ofSeconds(1))) {
            assertThatThrownBy(() -> session.awaitSuccess(Duration.ofMillis(50)))
                    .isInstanceOf(FfmpegException.class)
                    .hasMessageContaining("did not exit");
            assertThat(process.destroyed.get()).isTrue();
        }
    }

    private static final class ScriptedProcess extends Process {
        private final InputStream stdout;
        private final InputStream stderr;
        private final int exitCode;
        private final boolean exitsOnWait;
        private final AtomicBoolean stdinClosed = new AtomicBoolean();
        private final AtomicBoolean destroyed = new AtomicBoolean();
        private final OutputStream stdin = new ByteArrayOutputStream() {
            @Override
            public void close() throws IOException {
                stdinClosed.set(true);
                super.close();
            }
        };

        private ScriptedProcess(InputStream stdout, InputStream stderr, int exitCode) {
            this(stdout, stderr, exitCode, true);
        }

        private ScriptedProcess(InputStream stdout, InputStream stderr, int exitCode, boolean exitsOnWait) {
            this.stdout = stdout;
            this.stderr = stderr;
            this.exitCode = exitCode;
            this.exitsOnWait = exitsOnWait;
        }

        @Override
        public OutputStream getOutputStream() {
            return stdin;
        }

        @Override
        public InputStream getInputStream() {
            return stdout;
        }

        @Override
        public InputStream getErrorStream() {
            return stderr;
        }

        @Override
        public int waitFor() {
            return exitCode;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            return exitsOnWait;
        }

        @Override
        public int exitValue() {
            return exitCode;
        }

        @Override
        public void destroy() {
            destroyed.set(true);
        }

        @Override
        public Process destroyForcibly() {
            destroyed.set(true);
            return this;
        }

        @Override
        public boolean isAlive() {
            return !destroyed.get();
        }
    }
}
