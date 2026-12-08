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

package party.maigo.visiondisplay.cli.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.format.VfFrame;
import party.maigo.visiondisplay.core.format.VfReader;
import party.maigo.visiondisplay.core.format.VfWriter;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

final class CommandExecutorTest {
    @Test
    void encodesSimulatedRawStreamAndSkipsSubThresholdTilesInLossyDeltaMode(@TempDir Path tempDir) throws IOException {
        Path input = Files.write(tempDir.resolve("clip.mp4"), new byte[] {0});
        Path losslessOut = tempDir.resolve("lossless.vf");
        Path lossyOut = tempDir.resolve("lossy.vf");
        Path fakeFfmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();

        // Pick two palette colours that are close (differ by <= 25 per channel) and one far colour.
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        int baseArgb = palette.argb(4);
        int closeArgb = palette.argb(5);
        int farArgb = palette.argb(16);

        byte[] rawStream = concat(
                solidRgb24(Canvas.MAP_SIZE, Canvas.MAP_SIZE, baseArgb),
                solidRgb24(Canvas.MAP_SIZE, Canvas.MAP_SIZE, closeArgb),
                solidRgb24(Canvas.MAP_SIZE, Canvas.MAP_SIZE, farArgb));

        var capturedCommand = new AtomicReference<List<String>>();
        var outBytes = new ByteArrayOutputStream();
        var out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);

        int losslessExit = CommandExecutor.executeEncode(
                new EncodeCommand(
                        input.toString(),
                        losslessOut,
                        1,
                        1,
                        10,
                        FitMode.FIT,
                        DitherMode.NONE,
                        10,
                        0,
                        false,
                        fakeFfmpeg),
                out,
                () -> 0L,
                cmd -> {
                    capturedCommand.set(cmd);
                    return fakeProcess(rawStream, 0);
                },
                ignored -> fakeFfmpeg,
                Duration.ofSeconds(2));

        int lossyExit = CommandExecutor.executeEncode(
                new EncodeCommand(
                        input.toString(), lossyOut, 1, 1, 10, FitMode.FIT, DitherMode.NONE, 10, 40, false, fakeFfmpeg),
                out,
                () -> 0L,
                cmd -> fakeProcess(rawStream, 0),
                ignored -> fakeFfmpeg,
                Duration.ofSeconds(2));

        assertThat(losslessExit).isEqualTo(0);
        assertThat(lossyExit).isEqualTo(0);
        assertThat(capturedCommand.get()).contains("-protocol_whitelist", "file", "-format_whitelist");
        assertThat(Files.exists(losslessOut)).isTrue();
        assertThat(Files.exists(tempDir.resolve("lossless.vf.part"))).isFalse();

        try (VfReader reader = VfReader.open(losslessOut, palette)) {
            assertThat(reader.header().frameCount()).isEqualTo(3);
            VfFrame f0 = reader.readNextFrame().orElseThrow();
            VfFrame f1 = reader.readNextFrame().orElseThrow();
            VfFrame f2 = reader.readNextFrame().orElseThrow();
            assertThat(f0.changedTileCount()).isEqualTo(Canvas.TILES_PER_MAP);
            assertThat(f1.changedTileCount()).isEqualTo(Canvas.TILES_PER_MAP);
            assertThat(f2.changedTileCount()).isEqualTo(Canvas.TILES_PER_MAP);
        }

        try (VfReader reader = VfReader.open(lossyOut, palette)) {
            assertThat(reader.header().frameCount()).isEqualTo(3);
            VfFrame f0 = reader.readNextFrame().orElseThrow();
            VfFrame f1 = reader.readNextFrame().orElseThrow();
            VfFrame f2 = reader.readNextFrame().orElseThrow();
            assertThat(f0.changedTileCount()).isEqualTo(Canvas.TILES_PER_MAP);
            assertThat(f1.changedTileCount()).isEqualTo(0);
            assertThat(f2.changedTileCount()).isEqualTo(Canvas.TILES_PER_MAP);
        }
    }

    @Test
    void deletesPartialOutputWhenFfmpegFails(@TempDir Path tempDir) throws IOException {
        Path input = Files.write(tempDir.resolve("clip.mp4"), new byte[] {0});
        Path output = tempDir.resolve("failed.vf");
        Path fakeFfmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();
        var out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CommandExecutor.executeEncode(
                        new EncodeCommand(
                                input.toString(),
                                output,
                                1,
                                1,
                                10,
                                FitMode.FIT,
                                DitherMode.NONE,
                                10,
                                0,
                                false,
                                fakeFfmpeg),
                        out,
                        () -> 0L,
                        cmd -> fakeProcess(new byte[10], 1),
                        ignored -> fakeFfmpeg,
                        Duration.ofSeconds(2)))
                .isInstanceOf(RuntimeException.class);

        assertThat(Files.exists(output)).isFalse();
        assertThat(Files.exists(tempDir.resolve("failed.vf.part"))).isFalse();
    }

    @Test
    void printsInfoAndVerifiesValidAndCorruptVfFiles(@TempDir Path tempDir) throws IOException {
        Path validVf = writeSampleVf(tempDir.resolve("valid.vf"), 3);
        Path corruptVf = Files.write(tempDir.resolve("corrupt.vf"), new byte[] {'V', 'D', 'F', 0, 99, 0});

        var infoOut = new ByteArrayOutputStream();
        int infoCode = CommandExecutor.executeInfo(
                new InfoCommand(validVf), new PrintStream(infoOut, true, StandardCharsets.UTF_8));

        var verifyOut = new ByteArrayOutputStream();
        int verifyOkCode = CommandExecutor.executeVerify(
                new VerifyCommand(validVf), new PrintStream(verifyOut, true, StandardCharsets.UTF_8));

        assertThat(infoCode).isEqualTo(0);
        String infoText = infoOut.toString(StandardCharsets.UTF_8);
        assertThat(infoText)
                .contains("1x1 maps")
                .contains("Frames: 3")
                .contains("Blocks: 2")
                .contains("Palette hash:");

        assertThat(verifyOkCode).isEqualTo(0);
        assertThat(verifyOut.toString(StandardCharsets.UTF_8)).contains("OK");

        assertThatThrownBy(() -> CommandExecutor.executeVerify(
                        new VerifyCommand(corruptVf),
                        new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void rendersPreviewPngForSpecificVfFrameAndRange(@TempDir Path tempDir) throws IOException {
        Path sampleVf = writeSampleVf(tempDir.resolve("sample.vf"), 3);
        Path frame1Png = tempDir.resolve("frame1.png");
        Path rangeDir = tempDir.resolve("frames");
        var out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);

        int singleCode = CommandExecutor.executePreview(
                new PreviewCommand(sampleVf, frame1Png, null, 1, 1, 1, 1, FitMode.FIT, DitherMode.BAYER), out);
        int rangeCode = CommandExecutor.executePreview(
                new PreviewCommand(sampleVf, null, rangeDir, 0, 2, 1, 1, FitMode.FIT, DitherMode.BAYER), out);

        assertThat(singleCode).isEqualTo(0);
        assertThat(rangeCode).isEqualTo(0);

        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        BufferedImage rendered;
        try (InputStream pngIn = Files.newInputStream(frame1Png)) {
            rendered = ImageIO.read(pngIn);
        }
        assertThat(rendered.getWidth()).isEqualTo(Canvas.MAP_SIZE);
        assertThat(rendered.getHeight()).isEqualTo(Canvas.MAP_SIZE);
        assertThat(rendered.getRGB(0, 0)).isEqualTo(palette.argb(12));

        assertThat(Files.isRegularFile(rangeDir.resolve("frame-000000.png"))).isTrue();
        assertThat(Files.isRegularFile(rangeDir.resolve("frame-000001.png"))).isTrue();
        assertThat(Files.isRegularFile(rangeDir.resolve("frame-000002.png"))).isTrue();
    }

    @Test
    void rendersPreviewPngForStillImage(@TempDir Path tempDir) throws IOException {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        int targetArgb = palette.argb(16);
        Path sourcePng = tempDir.resolve("source.png");
        Path previewPng = tempDir.resolve("preview.png");

        var sourceImage = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                sourceImage.setRGB(x, y, targetArgb);
            }
        }
        try (OutputStream pngOut = Files.newOutputStream(sourcePng)) {
            ImageIO.write(sourceImage, "png", pngOut);
        }

        var out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        int code = CommandExecutor.executePreview(
                new PreviewCommand(sourcePng, previewPng, null, 0, 0, 1, 1, FitMode.STRETCH, DitherMode.NONE), out);

        assertThat(code).isEqualTo(0);
        BufferedImage rendered;
        try (InputStream pngIn = Files.newInputStream(previewPng)) {
            rendered = ImageIO.read(pngIn);
        }
        assertThat(rendered.getWidth()).isEqualTo(Canvas.MAP_SIZE);
        assertThat(rendered.getHeight()).isEqualTo(Canvas.MAP_SIZE);
        assertThat(rendered.getRGB(0, 0)).isEqualTo(targetArgb);
    }

    private static Path writeSampleVf(Path path, int frameCount) throws IOException {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        byte[] frame = new byte[Canvas.MAP_BYTES];

        try (VfWriter writer = new VfWriter(path, 1, 1, 10, 1, palette, false, 2)) {
            for (int i = 0; i < frameCount; i++) {
                byte index = (byte) (8 + i * 4);
                Arrays.fill(frame, index);
                writer.writeFrame(frame, false);
            }
            writer.finish();
        }

        return path;
    }

    private static byte[] solidRgb24(int width, int height, int argb) {
        byte[] out = new byte[width * height * 3];
        byte r = (byte) ((argb >>> 16) & 0xFF);
        byte g = (byte) ((argb >>> 8) & 0xFF);
        byte b = (byte) (argb & 0xFF);

        for (int i = 0; i < out.length; i += 3) {
            out[i] = r;
            out[i + 1] = g;
            out[i + 2] = b;
        }

        return out;
    }

    private static byte[] concat(byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) {
            total += a.length;
        }
        byte[] result = new byte[total];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, result, pos, a.length);
            pos += a.length;
        }
        return result;
    }

    private static Process fakeProcess(byte[] stdout, int exitCode) {
        return new Process() {
            private final InputStream in = new ByteArrayInputStream(stdout);
            private final InputStream err = new ByteArrayInputStream(new byte[0]);
            private final OutputStream out = new ByteArrayOutputStream();

            @Override
            public OutputStream getOutputStream() {
                return out;
            }

            @Override
            public InputStream getInputStream() {
                return in;
            }

            @Override
            public InputStream getErrorStream() {
                return err;
            }

            @Override
            public int waitFor() {
                return exitCode;
            }

            @Override
            public boolean waitFor(long timeout, TimeUnit unit) {
                return true;
            }

            @Override
            public int exitValue() {
                return exitCode;
            }

            @Override
            public void destroy() {}

            @Override
            public boolean isAlive() {
                return false;
            }
        };
    }
}
