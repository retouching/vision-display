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

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import party.maigo.visiondisplay.api.source.FitMode;

/**
 * Builds hardened FFmpeg argument lists for {@link ProcessBuilder} without any shell invocation (L7, S10).
 *
 * <p>Enforces {@code -protocol_whitelist file}, container format allow-listing and {@code file:<absolutePath>}
 * prefixing so hostile input names cannot trigger network protocols or be parsed as FFmpeg flags.
 */
public final class FfmpegCommandBuilder {
    static final String ALLOWED_PROTOCOLS = "file";
    static final String ALLOWED_FORMATS = "mp4,mov,matroska,webm,avi,ogg,gif,image2,mpegts";

    // Matches multi-character FFmpeg protocol prefixes (e.g. http:, concat:, file:, pipe:) while permitting Windows
    // single-letter drive prefixes such as C:\.
    private static final Pattern PROTOCOL_PREFIX = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]+:");

    private FfmpegCommandBuilder() {}

    /**
     * Builds the immutable argument list for decoding {@code rawInput} into a raw {@code rgb24} stream on stdout.
     *
     * @param ffmpegBinary absolute path to the FFmpeg executable
     * @param rawInput raw local file path supplied by the caller
     * @param width target frame width in pixels ({@code >= 1})
     * @param height target frame height in pixels ({@code >= 1})
     * @param fps target frame rate ({@code 1..20})
     * @param fitMode scaling fit mode
     * @return immutable command list suitable for {@link ProcessBuilder}
     * @throws IllegalArgumentException if any argument violates S10 validation
     */
    public static List<String> build(
            Path ffmpegBinary, String rawInput, int width, int height, int fps, FitMode fitMode) {
        Objects.requireNonNull(ffmpegBinary, "ffmpegBinary");
        Objects.requireNonNull(rawInput, "rawInput");
        Objects.requireNonNull(fitMode, "fitMode");

        if (!ffmpegBinary.isAbsolute()) {
            throw new IllegalArgumentException("ffmpeg binary must be an absolute path: " + ffmpegBinary);
        }
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("target dimensions must be positive: " + width + "x" + height);
        }
        if (fps < 1 || fps > 20) {
            throw new IllegalArgumentException("fps must be in 1..20: " + fps);
        }

        Path inputPath = validateLocalInput(rawInput);
        String scaleFilter = scaleFilter(width, height, fitMode);

        return List.of(
                ffmpegBinary.toAbsolutePath().normalize().toString(),
                "-nostdin",
                "-hide_banner",
                "-loglevel",
                "error",
                "-protocol_whitelist",
                ALLOWED_PROTOCOLS,
                "-format_whitelist",
                ALLOWED_FORMATS,
                "-i",
                "file:" + inputPath,
                "-vf",
                scaleFilter,
                "-r",
                Integer.toString(fps),
                "-f",
                "rawvideo",
                "-pix_fmt",
                "rgb24",
                "pipe:1");
    }

    private static Path validateLocalInput(String rawInput) {
        if (rawInput.isBlank()) {
            throw new IllegalArgumentException("input file path must not be blank");
        }
        if (rawInput.contains("://") || PROTOCOL_PREFIX.matcher(rawInput).find()) {
            throw new IllegalArgumentException("input refused: only local files are allowed");
        }

        Path parsed;
        try {
            parsed = Path.of(rawInput);
        } catch (InvalidPathException invalid) {
            throw new IllegalArgumentException("input refused: invalid file path", invalid);
        }

        Path resolved = parsed.toAbsolutePath().normalize();
        if (!Files.isRegularFile(resolved)) {
            throw new IllegalArgumentException("input refused: local regular file not found (" + rawInput + ")");
        }

        return resolved;
    }

    private static String scaleFilter(int width, int height, FitMode fitMode) {
        return switch (fitMode) {
            case STRETCH -> "scale=" + width + ":" + height;
            case FIT ->
                "scale="
                        + width
                        + ":"
                        + height
                        + ":force_original_aspect_ratio=decrease,pad="
                        + width
                        + ":"
                        + height
                        + ":(ow-iw)/2:(oh-ih)/2:color=black";
            case FILL ->
                "scale=" + width + ":" + height + ":force_original_aspect_ratio=increase,crop=" + width + ":" + height;
        };
    }
}
