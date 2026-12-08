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

package party.maigo.visiondisplay.plugin.command;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.block.BlockFace;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.RenderOptions;

/** Typed command argument parsers that return {@code null} or a refusal instead of throwing. */
final class ArgumentParsers {
    private static final Pattern SIZE_PATTERN = Pattern.compile("^([0-9]+)[xX]([0-9]+)$");

    private ArgumentParsers() {}

    record ScreenSize(int columns, int rows) {}

    record ParsedOptions(
            @Nullable RenderOptions options, @Nullable String invalidToken) {}

    static @Nullable ScreenSize parseSize(String raw, int maxColumns, int maxRows) {
        Matcher matcher = SIZE_PATTERN.matcher(raw);
        if (!matcher.matches()) {
            return null;
        }

        try {
            int columns = Integer.parseInt(matcher.group(1));
            int rows = Integer.parseInt(matcher.group(2));

            if (columns < 1 || columns > maxColumns || rows < 1 || rows > maxRows) {
                return null;
            }

            return new ScreenSize(columns, rows);
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    static ParsedOptions parseRenderOptions(String[] args, int fromIndex) {
        RenderOptions.Builder builder = RenderOptions.builder();

        for (int i = fromIndex; i < args.length; i++) {
            String token = args[i];
            int eq = token.indexOf('=');
            if (eq <= 0 || eq == token.length() - 1) {
                return new ParsedOptions(null, token);
            }

            String key = token.substring(0, eq).toLowerCase(Locale.ROOT);
            String value = token.substring(eq + 1).toUpperCase(Locale.ROOT);

            switch (key) {
                case "fit" -> {
                    FitMode fit = parseFit(value);
                    if (fit == null) {
                        return new ParsedOptions(null, token);
                    }
                    builder.fitMode(fit);
                }
                case "dither" -> {
                    DitherMode dither = parseDither(value);
                    if (dither == null) {
                        return new ParsedOptions(null, token);
                    }
                    builder.ditherMode(dither);
                }
                case "alpha" -> {
                    Integer alpha = parseAlpha(value);
                    if (alpha == null) {
                        return new ParsedOptions(null, token);
                    }
                    builder.alphaThreshold(alpha);
                }
                default -> {
                    return new ParsedOptions(null, token);
                }
            }
        }

        return new ParsedOptions(builder.build(), null);
    }

    static @Nullable ScreenFacing toScreenFacing(BlockFace face) {
        return switch (face) {
            case NORTH -> ScreenFacing.NORTH;
            case SOUTH -> ScreenFacing.SOUTH;
            case EAST -> ScreenFacing.EAST;
            case WEST -> ScreenFacing.WEST;
            case UP -> ScreenFacing.UP;
            case DOWN -> ScreenFacing.DOWN;
            default -> null;
        };
    }

    private static @Nullable FitMode parseFit(String value) {
        try {
            return FitMode.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static @Nullable DitherMode parseDither(String value) {
        try {
            return DitherMode.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static @Nullable Integer parseAlpha(String value) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed >= 0 && parsed <= 255 ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
