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

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.cli.ffmpeg.FfmpegCommandBuilder;
import party.maigo.visiondisplay.cli.ffmpeg.FfmpegSession;
import party.maigo.visiondisplay.cli.progress.ProgressReporter;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.format.VfFrame;
import party.maigo.visiondisplay.core.format.VfHeader;
import party.maigo.visiondisplay.core.format.VfReader;
import party.maigo.visiondisplay.core.format.VfWriter;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.media.decode.ImageDecoder;
import party.maigo.visiondisplay.media.dither.Ditherer;
import party.maigo.visiondisplay.media.file.ImageConverter;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

/** Executes {@code encode}, {@code info}, {@code verify} and {@code preview} CLI commands. */
public final class CommandExecutor {
    private static final Duration PROGRESS_INTERVAL = Duration.ofSeconds(1);
    private static final Duration FFMPEG_EXIT_TIMEOUT = Duration.ofSeconds(10);
    private static final int PREVIEW_MAX_IMAGE_PIXELS = 67_108_864;
    private static final int[] EMPTY_SCRATCH = new int[0];
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private CommandExecutor() {}

    /**
     * Parses and executes a CLI invocation, writing normal output to {@code out} and errors to {@code err}.
     *
     * @param args raw command-line arguments
     * @param out standard output stream
     * @param err standard error stream
     * @param ticker monotonic clock for progress reporting
     * @param processStarter process starter seam
     * @param ffmpegLocator FFmpeg binary locator seam
     * @param readTimeout per-frame read timeout
     * @return process exit code ({@code 0} on success, {@code 2} on usage error, {@code 1} on runtime failure)
     */
    public static int dispatch(
            String[] args,
            PrintStream out,
            PrintStream err,
            Ticker ticker,
            Function<List<String>, Process> processStarter,
            Function<@Nullable Path, Path> ffmpegLocator,
            Duration readTimeout) {
        CliCommand command;
        try {
            command = CommandParser.parse(args);
        } catch (IllegalArgumentException invalid) {
            err.println("Error: " + invalid.getMessage());
            err.println();
            err.print(CommandParser.usage());
            return 2;
        }

        try {
            return switch (command) {
                case HelpCommand ignored -> {
                    out.print(CommandParser.usage());
                    yield 0;
                }
                case EncodeCommand encode ->
                    executeEncode(encode, out, ticker, processStarter, ffmpegLocator, readTimeout);
                case InfoCommand info -> executeInfo(info, out);
                case VerifyCommand verify -> executeVerify(verify, out);
                case PreviewCommand preview -> executePreview(preview, out);
            };
        } catch (VisionDisplayException
                | IllegalArgumentException
                | IllegalStateException
                | UncheckedIOException failure) {
            err.println("Error: " + failure.getMessage());
            return 1;
        }
    }

    static int executeEncode(
            EncodeCommand cmd,
            PrintStream out,
            Ticker ticker,
            Function<List<String>, Process> processStarter,
            Function<@Nullable Path, Path> ffmpegLocator,
            Duration readTimeout) {
        Objects.requireNonNull(cmd, "cmd");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(processStarter, "processStarter");
        Objects.requireNonNull(ffmpegLocator, "ffmpegLocator");
        Objects.requireNonNull(readTimeout, "readTimeout");

        int width = Math.multiplyExact(cmd.columns(), Canvas.MAP_SIZE);
        int height = Math.multiplyExact(cmd.rows(), Canvas.MAP_SIZE);
        int pixelCount = Math.multiplyExact(width, height);
        int rgb24Bytes = Math.multiplyExact(pixelCount, 3);
        int mapCount = Math.multiplyExact(cmd.columns(), cmd.rows());

        Path ffmpegBinary = ffmpegLocator.apply(cmd.ffmpegPath());
        List<String> ffmpegCommand =
                FfmpegCommandBuilder.build(ffmpegBinary, cmd.input(), width, height, cmd.fps(), cmd.fitMode());

        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        OklabPaletteTable paletteTable = OklabPaletteTable.from(palette);
        RenderOptions renderOptions = RenderOptions.builder()
                .fitMode(cmd.fitMode())
                .ditherMode(cmd.ditherMode())
                .build();

        byte[] rgb24Buffer = new byte[rgb24Bytes];
        int[] argbBuffer = new int[pixelCount];
        byte[] screenRows = new byte[pixelCount];
        byte[] tileOrder = new byte[pixelCount];
        byte[] previousTileOrder = new byte[pixelCount];
        boolean errorDiffusion = cmd.ditherMode() == DitherMode.FLOYD_STEINBERG;
        int[] scratchA = errorDiffusion ? Ditherer.allocateErrorRow(width) : EMPTY_SCRATCH;
        int[] scratchB = errorDiffusion ? Ditherer.allocateErrorRow(width) : EMPTY_SCRATCH;

        var progress = new ProgressReporter(out, ticker, PROGRESS_INTERVAL);
        int encodedFrames = 0;

        try (var partOutput = new AtomicPartOutput(cmd.output());
                var session = FfmpegSession.start(ffmpegCommand, processStarter, readTimeout)) {
            partOutput.attachResource(session);

            try (var writer = new VfWriter(
                    partOutput.partPath(),
                    cmd.columns(),
                    cmd.rows(),
                    cmd.fps(),
                    1,
                    palette,
                    cmd.loopRecommended(),
                    cmd.keyframeInterval())) {
                while (session.readFrame(rgb24Buffer)) {
                    rgb24ToArgb(rgb24Buffer, argbBuffer);
                    Ditherer.dither(
                            argbBuffer, width, height, renderOptions, paletteTable, screenRows, scratchA, scratchB);
                    Canvas.fromScreenRows(screenRows, cmd.columns(), cmd.rows(), tileOrder);

                    boolean isKeyFrame = encodedFrames == 0 || (encodedFrames % cmd.keyframeInterval()) == 0;
                    if (!isKeyFrame && cmd.lossyDeltaThreshold() > 0) {
                        LossyTileFilter.suppressSubThresholdTiles(
                                previousTileOrder, tileOrder, mapCount, palette, cmd.lossyDeltaThreshold());
                    }

                    writer.writeFrame(tileOrder, false);
                    System.arraycopy(tileOrder, 0, previousTileOrder, 0, pixelCount);
                    encodedFrames++;
                    progress.report(encodedFrames);
                }

                session.awaitSuccess(FFMPEG_EXIT_TIMEOUT);
                writer.finish();
            }

            partOutput.attachResource(null);
            partOutput.commit();
            long finalBytes = Files.size(cmd.output());
            progress.finish(encodedFrames, finalBytes, cmd.output());
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to write encoded .vf file", failure);
        }

        return 0;
    }

    static int executeInfo(InfoCommand cmd, PrintStream out) {
        Objects.requireNonNull(cmd, "cmd");
        Objects.requireNonNull(out, "out");

        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        long fileBytes;
        try {
            fileBytes = Files.size(cmd.file());
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to stat .vf file", failure);
        }

        try (VfReader reader = VfReader.open(cmd.file(), palette)) {
            VfHeader header = reader.header();
            double fps = (double) header.fpsNumerator() / (double) header.fpsDenominator();
            double durationSeconds = header.durationNanos() / NANOS_PER_SECOND;
            double kbps = durationSeconds > 0.0 ? (fileBytes * 8.0) / (durationSeconds * 1000.0) : 0.0;

            out.printf(Locale.ROOT, "File: %s%n", cmd.file());
            out.printf(Locale.ROOT, "Size: %d bytes%n", fileBytes);
            out.printf(
                    Locale.ROOT,
                    "Dimensions: %dx%d maps (%dx%d pixels)%n",
                    header.columns(),
                    header.rows(),
                    header.columns() * Canvas.MAP_SIZE,
                    header.rows() * Canvas.MAP_SIZE);
            out.printf(
                    Locale.ROOT, "Frame rate: %.3f fps (%d/%d)%n", fps, header.fpsNumerator(), header.fpsDenominator());
            out.printf(Locale.ROOT, "Frames: %d%n", header.frameCount());
            out.printf(Locale.ROOT, "Duration: %.2f s%n", durationSeconds);
            out.printf(Locale.ROOT, "Blocks: %d%n", header.blockCount());
            out.printf(Locale.ROOT, "Loop recommended: %s%n", header.loopRecommended());
            out.printf(Locale.ROOT, "Palette hash: %016x%n", header.paletteHash());
            out.printf(Locale.ROOT, "Average bitrate: %.1f kbps%n", kbps);
        }

        return 0;
    }

    static int executeVerify(VerifyCommand cmd, PrintStream out) {
        Objects.requireNonNull(cmd, "cmd");
        Objects.requireNonNull(out, "out");

        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        try (VfReader reader = VfReader.open(cmd.file(), palette)) {
            VfHeader header = reader.header();
            long[] masks = new long[header.mapCount()];
            byte[] tileData = new byte[Math.multiplyExact(header.mapCount(), Canvas.MAP_BYTES)];
            int framesRead = 0;

            while (reader.readNextFrameInto(masks, tileData) >= 0) {
                framesRead++;
            }

            if (framesRead != header.frameCount()) {
                throw new InvalidVfException(
                        "vf frame count mismatch: header declares " + header.frameCount() + ", read " + framesRead);
            }

            out.printf(
                    Locale.ROOT,
                    "OK: %s (%d frames, %d blocks, %dx%d maps)%n",
                    cmd.file(),
                    framesRead,
                    header.blockCount(),
                    header.columns(),
                    header.rows());
        }

        return 0;
    }

    static int executePreview(PreviewCommand cmd, PrintStream out) {
        Objects.requireNonNull(cmd, "cmd");
        Objects.requireNonNull(out, "out");

        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        if (isVfFile(cmd.input())) {
            previewVf(cmd, palette, out);
        } else {
            previewImage(cmd, palette, out);
        }

        return 0;
    }

    private static void previewVf(PreviewCommand cmd, MapPalette palette, PrintStream out) {
        try (VfReader reader = VfReader.open(cmd.input(), palette)) {
            VfHeader header = reader.header();
            if (cmd.toFrame() >= header.frameCount()) {
                throw new IllegalArgumentException(
                        "frame index out of range: " + cmd.toFrame() + " (frameCount=" + header.frameCount() + ")");
            }

            int mapCount = header.mapCount();
            int pixelCount = Math.multiplyExact(mapCount, Canvas.MAP_BYTES);
            byte[] canvas = new byte[pixelCount];
            byte[] screenRows = new byte[pixelCount];
            long[] masks = new long[mapCount];
            byte[] tileData = new byte[pixelCount];

            reader.seekToFrame(cmd.fromFrame(), canvas);

            Path singleOut = cmd.output();
            if (singleOut != null) {
                writeIndexedPng(canvas, screenRows, header.columns(), header.rows(), palette, singleOut);
                out.printf(Locale.ROOT, "Wrote frame %d to %s%n", cmd.fromFrame(), singleOut);
                return;
            }

            Path outDir = Objects.requireNonNull(cmd.outputDir(), "outputDir");
            Files.createDirectories(outDir);

            for (int frame = cmd.fromFrame(); frame <= cmd.toFrame(); frame++) {
                if (frame > cmd.fromFrame()) {
                    if (reader.readNextFrameInto(masks, tileData) < 0) {
                        throw new InvalidVfException("vf unexpected end of stream at frame " + frame);
                    }
                    VfFrame.applyDeltaToCanvas(masks, tileData, canvas);
                }

                Path frameOut = outDir.resolve(String.format(Locale.ROOT, "frame-%06d.png", frame));
                writeIndexedPng(canvas, screenRows, header.columns(), header.rows(), palette, frameOut);
            }

            out.printf(
                    Locale.ROOT,
                    "Wrote %d frames (%d..%d) to %s%n",
                    cmd.toFrame() - cmd.fromFrame() + 1,
                    cmd.fromFrame(),
                    cmd.toFrame(),
                    outDir);
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to write preview PNG", failure);
        }
    }

    private static void previewImage(PreviewCommand cmd, MapPalette palette, PrintStream out) {
        Path singleOut = cmd.output();
        if (singleOut == null) {
            throw new IllegalArgumentException("image preview requires -o <out.png>");
        }

        try {
            byte[] bytes = Files.readAllBytes(cmd.input());
            var converter = new ImageConverter(new ImageDecoder(PREVIEW_MAX_IMAGE_PIXELS));
            RenderOptions options = RenderOptions.builder()
                    .fitMode(cmd.fitMode())
                    .ditherMode(cmd.ditherMode())
                    .build();

            IndexedFrame frame = converter.convert(bytes, options, cmd.columns(), cmd.rows(), palette);
            byte[] screenRows = new byte[frame.pixels().length];
            writeIndexedPng(frame.pixels(), screenRows, cmd.columns(), cmd.rows(), palette, singleOut);
            out.printf(Locale.ROOT, "Wrote preview to %s%n", singleOut);
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to render image preview", failure);
        }
    }

    private static void writeIndexedPng(
            byte[] tileOrder, byte[] screenRows, int columns, int rows, MapPalette palette, Path destination)
            throws IOException {
        int width = Math.multiplyExact(columns, Canvas.MAP_SIZE);
        int height = Math.multiplyExact(rows, Canvas.MAP_SIZE);
        Canvas.toScreenRows(tileOrder, columns, rows, screenRows);

        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] rowArgb = new int[width];

        for (int y = 0; y < height; y++) {
            int rowBase = y * width;
            for (int x = 0; x < width; x++) {
                rowArgb[x] = palette.argb(Byte.toUnsignedInt(screenRows[rowBase + x]));
            }
            image.setRGB(0, y, width, 1, rowArgb, 0, width);
        }

        try (var part = new AtomicPartOutput(destination)) {
            try (OutputStream out = Files.newOutputStream(part.partPath())) {
                if (!ImageIO.write(image, "png", out)) {
                    throw new IOException("no PNG writer available");
                }
            }

            part.commit();
        }
    }

    private static boolean isVfFile(Path path) {
        try (var in = Files.newInputStream(path)) {
            byte[] magic = in.readNBytes(4);
            return magic.length == 4 && magic[0] == 'V' && magic[1] == 'D' && magic[2] == 'F' && magic[3] == 0;
        } catch (IOException failure) {
            throw new UncheckedIOException("failed to read input file " + path, failure);
        }
    }

    private static void rgb24ToArgb(byte[] rgb24, int[] argb) {
        int src = 0;
        for (int i = 0; i < argb.length; i++) {
            int r = rgb24[src] & 0xFF;
            int g = rgb24[src + 1] & 0xFF;
            int b = rgb24[src + 2] & 0xFF;
            argb[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            src += 3;
        }
    }
}
