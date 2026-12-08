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
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.core.format.VfHeader;

/**
 * Parsed arguments for {@code preview}.
 *
 * @param input path to a {@code .vf} video or a still image
 * @param output single PNG output path, or {@code null} when writing a range to {@code outputDir}
 * @param outputDir output directory for a frame range, or {@code null} when writing a single PNG
 * @param fromFrame first zero-based frame index to render
 * @param toFrame last inclusive zero-based frame index to render
 * @param columns target width in maps when previewing a still image
 * @param rows target height in maps when previewing a still image
 * @param fitMode fit mode when previewing a still image
 * @param ditherMode dither mode when previewing a still image
 */
record PreviewCommand(
        Path input,
        @Nullable Path output,
        @Nullable Path outputDir,
        int fromFrame,
        int toFrame,
        int columns,
        int rows,
        FitMode fitMode,
        DitherMode ditherMode)
        implements CliCommand {
    PreviewCommand {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(fitMode, "fitMode");
        Objects.requireNonNull(ditherMode, "ditherMode");

        if ((output == null) == (outputDir == null)) {
            throw new IllegalArgumentException("preview requires either -o <out.png> or --out-dir <dir>");
        }
        if (fromFrame < 0 || toFrame < fromFrame) {
            throw new IllegalArgumentException("invalid frame range: " + fromFrame + ".." + toFrame);
        }
        if (output != null && fromFrame != toFrame) {
            throw new IllegalArgumentException(
                    "single -o output cannot be used with a frame range: " + fromFrame + ".." + toFrame);
        }
        if (columns < 1 || columns > 255 || rows < 1 || rows > 255 || columns * rows > VfHeader.MAX_MAPS) {
            throw new IllegalArgumentException("invalid preview size: " + columns + "x" + rows);
        }
    }
}
