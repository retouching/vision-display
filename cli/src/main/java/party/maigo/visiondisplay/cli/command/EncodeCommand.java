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
 * Parsed arguments for {@code encode}.
 *
 * @param input raw input path string (validated by the FFmpeg command builder under S10)
 * @param output destination {@code .vf} path
 * @param columns screen width in maps ({@code 1..255})
 * @param rows screen height in maps ({@code 1..255}, {@code columns * rows <= 256})
 * @param fps target frame rate ({@code 1..20})
 * @param fitMode scaling fit mode
 * @param ditherMode colour dithering mode
 * @param keyframeInterval maximum frames per block ({@code >= 1})
 * @param lossyDeltaThreshold per-channel RGB threshold ({@code 0..255}); {@code 0} is lossless
 * @param loopRecommended whether to set the loop-recommended flag in the header
 * @param ffmpegPath optional explicit path to the FFmpeg binary
 */
record EncodeCommand(
        String input,
        Path output,
        int columns,
        int rows,
        int fps,
        FitMode fitMode,
        DitherMode ditherMode,
        int keyframeInterval,
        int lossyDeltaThreshold,
        boolean loopRecommended,
        @Nullable Path ffmpegPath)
        implements CliCommand {
    EncodeCommand {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(fitMode, "fitMode");
        Objects.requireNonNull(ditherMode, "ditherMode");

        if (input.isBlank()) {
            throw new IllegalArgumentException("input path must not be blank");
        }
        if (columns < 1 || columns > 255 || rows < 1 || rows > 255 || columns * rows > VfHeader.MAX_MAPS) {
            throw new IllegalArgumentException("invalid screen size: " + columns + "x" + rows);
        }
        if (fps < 1 || fps > 20) {
            throw new IllegalArgumentException("fps must be in 1..20: " + fps);
        }
        if (keyframeInterval < 1) {
            throw new IllegalArgumentException("keyframe interval must be positive: " + keyframeInterval);
        }
        if (lossyDeltaThreshold < 0 || lossyDeltaThreshold > 255) {
            throw new IllegalArgumentException("lossy delta threshold must be in 0..255: " + lossyDeltaThreshold);
        }
    }
}
