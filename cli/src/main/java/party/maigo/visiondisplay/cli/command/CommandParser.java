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

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.core.format.VfHeader;

/** Parses CLI arguments into validated {@link CliCommand} instances. */
final class CommandParser {
    private static final int DEFAULT_FPS = 20;
    private static final int DEFAULT_KEYFRAME_SECONDS = 5;
    private static final int DEFAULT_PREVIEW_COLUMNS = 4;
    private static final int DEFAULT_PREVIEW_ROWS = 3;

    private CommandParser() {}

    static CliCommand parse(String[] args) {
        Objects.requireNonNull(args, "args");

        if (args.length == 0) {
            return new HelpCommand("");
        }

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        return switch (subcommand) {
            case "-h", "--help", "help" -> new HelpCommand(args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "");
            case "encode" -> parseEncode(args);
            case "info" -> parseSingleFile(args, "info");
            case "verify" -> parseSingleFile(args, "verify");
            case "preview" -> parsePreview(args);
            default -> throw new IllegalArgumentException("unknown command: " + args[0]);
        };
    }

    static String usage() {
        return """
                Vision Display CLI

                Commands:
                  encode <input> -o <output.vf> --size <cols>x<rows> [options]
                  info <file.vf>
                  verify <file.vf>
                  preview <file.vf|image> [--frame <n> | --from-frame <n> --to-frame <m>] (-o <out.png> | --out-dir <dir>)

                Encode options:
                  --size <cols>x<rows>              Target screen size in maps (required, max 256 maps)
                  -o, --output <output.vf>          Output .vf path (or second positional argument)
                  --fps <1..20>                     Target frame rate (default: 20)
                  --fit <fit|fill|stretch>          Scaling fit mode (default: fit)
                  --dither <none|bayer|blue_noise|floyd_steinberg>
                                                    Dithering mode (default: bayer)
                  --keyframe-interval <frames>      Frames per keyframe block (default: 5 seconds; alias: --keyframe <frames|Ns>)
                  --lossy-delta <0..255>            Per-channel RGB threshold to skip unchanged tiles (default: 0; alias: --threshold)
                  --loop                            Mark loop playback as recommended in the header
                  --ffmpeg <path>                   Explicit path to the FFmpeg binary
                """;
    }

    private static EncodeCommand parseEncode(String[] args) {
        String input = null;
        Path output = null;
        int columns = -1;
        int rows = -1;
        int fps = DEFAULT_FPS;
        FitMode fitMode = FitMode.FIT;
        DitherMode ditherMode = DitherMode.BAYER;
        String rawKeyframe = null;
        int lossyThreshold = 0;
        boolean loopRecommended = false;
        Path ffmpegPath = null;
        boolean endOfOptions = false;

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (endOfOptions) {
                if (input == null) {
                    input = arg;
                } else if (output == null) {
                    output = Path.of(arg);
                } else {
                    throw new IllegalArgumentException("unexpected positional argument: " + arg);
                }
                continue;
            }

            switch (arg) {
                case "--" -> endOfOptions = true;
                case "-o", "--output" -> output = Path.of(requireValue(args, ++i, arg));
                case "--size" -> {
                    int[] dims = parseSize(requireValue(args, ++i, arg));
                    columns = dims[0];
                    rows = dims[1];
                }
                case "--fps" -> fps = parseIntInRange(requireValue(args, ++i, arg), 1, 20, "--fps");
                case "--fit" -> fitMode = parseFitMode(requireValue(args, ++i, arg));
                case "--dither" -> ditherMode = parseDitherMode(requireValue(args, ++i, arg));
                case "--keyframe-interval", "--keyframe" -> rawKeyframe = requireValue(args, ++i, arg);
                case "--lossy-delta", "--threshold" ->
                    lossyThreshold = parseIntInRange(requireValue(args, ++i, arg), 0, 255, arg);
                case "--loop" -> loopRecommended = true;
                case "--ffmpeg" -> ffmpegPath = Path.of(requireValue(args, ++i, arg));
                default -> {
                    if (arg.startsWith("-")) {
                        throw new IllegalArgumentException("unknown encode option: " + arg);
                    }
                    if (input == null) {
                        input = arg;
                    } else if (output == null) {
                        output = Path.of(arg);
                    } else {
                        throw new IllegalArgumentException("unexpected positional argument: " + arg);
                    }
                }
            }
        }

        if (input == null) {
            throw new IllegalArgumentException("encode requires an input file");
        }
        if (output == null) {
            throw new IllegalArgumentException("encode requires an output file (-o <output.vf>)");
        }
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("encode requires --size <cols>x<rows>");
        }

        int keyframeInterval = rawKeyframe == null
                ? Math.multiplyExact(fps, DEFAULT_KEYFRAME_SECONDS)
                : parseKeyframeInterval(rawKeyframe, fps);

        return new EncodeCommand(
                input,
                output,
                columns,
                rows,
                fps,
                fitMode,
                ditherMode,
                keyframeInterval,
                lossyThreshold,
                loopRecommended,
                ffmpegPath);
    }

    private static CliCommand parseSingleFile(String[] args, String name) {
        if (args.length != 2) {
            throw new IllegalArgumentException(name + " requires exactly one <file.vf> argument");
        }

        Path file = Path.of(args[1]);
        return name.equals("info") ? new InfoCommand(file) : new VerifyCommand(file);
    }

    private static PreviewCommand parsePreview(String[] args) {
        Path input = null;
        Path output = null;
        Path outputDir = null;
        int fromFrame = 0;
        int toFrame = 0;
        boolean hasRangeEnd = false;
        int columns = DEFAULT_PREVIEW_COLUMNS;
        int rows = DEFAULT_PREVIEW_ROWS;
        FitMode fitMode = FitMode.FIT;
        DitherMode ditherMode = DitherMode.BAYER;
        boolean endOfOptions = false;

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (endOfOptions) {
                if (input == null) {
                    input = Path.of(arg);
                } else if (output == null) {
                    output = Path.of(arg);
                } else {
                    throw new IllegalArgumentException("unexpected positional argument: " + arg);
                }
                continue;
            }

            switch (arg) {
                case "--" -> endOfOptions = true;
                case "-o", "--output" -> output = Path.of(requireValue(args, ++i, arg));
                case "--out-dir" -> outputDir = Path.of(requireValue(args, ++i, arg));
                case "--frame" -> {
                    int frame = parseIntInRange(requireValue(args, ++i, arg), 0, Integer.MAX_VALUE, "--frame");
                    fromFrame = frame;
                    toFrame = frame;
                }
                case "--from-frame" ->
                    fromFrame = parseIntInRange(requireValue(args, ++i, arg), 0, Integer.MAX_VALUE, "--from-frame");
                case "--to-frame" -> {
                    toFrame = parseIntInRange(requireValue(args, ++i, arg), 0, Integer.MAX_VALUE, "--to-frame");
                    hasRangeEnd = true;
                }
                case "--size" -> {
                    int[] dims = parseSize(requireValue(args, ++i, arg));
                    columns = dims[0];
                    rows = dims[1];
                }
                case "--fit" -> fitMode = parseFitMode(requireValue(args, ++i, arg));
                case "--dither" -> ditherMode = parseDitherMode(requireValue(args, ++i, arg));
                default -> {
                    if (arg.startsWith("-")) {
                        throw new IllegalArgumentException("unknown preview option: " + arg);
                    }
                    if (input == null) {
                        input = Path.of(arg);
                    } else if (output == null) {
                        output = Path.of(arg);
                    } else {
                        throw new IllegalArgumentException("unexpected positional argument: " + arg);
                    }
                }
            }
        }

        if (input == null) {
            throw new IllegalArgumentException("preview requires an input file");
        }
        if (!hasRangeEnd) {
            toFrame = fromFrame;
        }

        return new PreviewCommand(input, output, outputDir, fromFrame, toFrame, columns, rows, fitMode, ditherMode);
    }

    private static String requireValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("missing value for option " + option);
        }

        return args[index];
    }

    private static int[] parseSize(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        int xIndex = lower.indexOf('x');
        if (xIndex <= 0 || xIndex >= lower.length() - 1 || lower.indexOf('x', xIndex + 1) >= 0) {
            throw new IllegalArgumentException("invalid size, expected <cols>x<rows>: " + text);
        }

        int columns = parseIntInRange(lower.substring(0, xIndex), 1, 255, "--size columns");
        int rows = parseIntInRange(lower.substring(xIndex + 1), 1, 255, "--size rows");
        if (Math.multiplyExact(columns, rows) > VfHeader.MAX_MAPS) {
            throw new IllegalArgumentException(
                    "size " + columns + "x" + rows + " exceeds maximum of " + VfHeader.MAX_MAPS + " maps");
        }

        return new int[] {columns, rows};
    }

    private static int parseKeyframeInterval(String text, int fps) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.endsWith("s")) {
            int seconds = parseIntInRange(lower.substring(0, lower.length() - 1), 1, 3600, "--keyframe");
            return Math.multiplyExact(seconds, fps);
        }

        return parseIntInRange(lower, 1, Integer.MAX_VALUE, "--keyframe-interval");
    }

    private static FitMode parseFitMode(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "fit" -> FitMode.FIT;
            case "fill" -> FitMode.FILL;
            case "stretch" -> FitMode.STRETCH;
            default -> throw new IllegalArgumentException("invalid --fit mode: " + text);
        };
    }

    private static DitherMode parseDitherMode(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "none" -> DitherMode.NONE;
            case "bayer" -> DitherMode.BAYER;
            case "blue_noise", "blue-noise" -> DitherMode.BLUE_NOISE;
            case "floyd_steinberg", "floyd-steinberg" -> DitherMode.FLOYD_STEINBERG;
            default -> throw new IllegalArgumentException("invalid --dither mode: " + text);
        };
    }

    private static int parseIntInRange(String text, int min, int max, String option) {
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("invalid integer for " + option + ": " + text, invalid);
        }

        if (value < min || value > max) {
            throw new IllegalArgumentException(option + " out of range [" + min + ".." + max + "]: " + value);
        }

        return value;
    }
}
