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

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;

final class CommandParserTest {
    @Test
    void parsesEncodeWithAllOptions() {
        CliCommand parsed = CommandParser.parse(new String[] {
            "encode",
            "clip.mp4",
            "-o",
            "out.vf",
            "--size",
            "4x3",
            "--fps",
            "15",
            "--fit",
            "fill",
            "--dither",
            "blue_noise",
            "--keyframe-interval",
            "45",
            "--lossy-delta",
            "12",
            "--loop",
            "--ffmpeg",
            "/usr/bin/ffmpeg"
        });

        assertThat(parsed)
                .isEqualTo(new EncodeCommand(
                        "clip.mp4",
                        Path.of("out.vf"),
                        4,
                        3,
                        15,
                        FitMode.FILL,
                        DitherMode.BLUE_NOISE,
                        45,
                        12,
                        true,
                        Path.of("/usr/bin/ffmpeg")));
    }

    @Test
    void parsesEncodeWithPositionalOutputAndAliases() {
        CliCommand parsed = CommandParser.parse(new String[] {
            "encode",
            "clip.mp4",
            "out.vf",
            "--size",
            "2x2",
            "--dither",
            "blue-noise",
            "--keyframe",
            "3s",
            "--threshold",
            "8"
        });

        assertThat(parsed)
                .isEqualTo(new EncodeCommand(
                        "clip.mp4",
                        Path.of("out.vf"),
                        2,
                        2,
                        20,
                        FitMode.FIT,
                        DitherMode.BLUE_NOISE,
                        60,
                        8,
                        false,
                        null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0x1", "1x0", "17x17", "256x1", "bad", "4x"})
    void refusesInvalidEncodeSize(String size) {
        assertThatThrownBy(() -> CommandParser.parse(new String[] {"encode", "a.mp4", "-o", "b.vf", "--size", size}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "21", "abc"})
    void refusesInvalidEncodeFps(String fps) {
        assertThatThrownBy(() -> CommandParser.parse(
                        new String[] {"encode", "a.mp4", "-o", "b.vf", "--size", "1x1", "--fps", fps}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesEncodeWithoutSizeOrOutput() {
        assertThatThrownBy(() -> CommandParser.parse(new String[] {"encode", "a.mp4", "--size", "1x1"}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CommandParser.parse(new String[] {"encode", "a.mp4", "-o", "b.vf"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesInfoAndVerifyCommands() {
        assertThat(CommandParser.parse(new String[] {"info", "video.vf"}))
                .isEqualTo(new InfoCommand(Path.of("video.vf")));
        assertThat(CommandParser.parse(new String[] {"verify", "video.vf"}))
                .isEqualTo(new VerifyCommand(Path.of("video.vf")));
    }

    @Test
    void parsesPreviewSingleFrameAndRange() {
        CliCommand single =
                CommandParser.parse(new String[] {"preview", "video.vf", "--frame", "5", "-o", "frame5.png"});
        CliCommand range = CommandParser.parse(
                new String[] {"preview", "video.vf", "--from-frame", "2", "--to-frame", "4", "--out-dir", "frames"});

        assertThat(single)
                .isEqualTo(new PreviewCommand(
                        Path.of("video.vf"), Path.of("frame5.png"), null, 5, 5, 4, 3, FitMode.FIT, DitherMode.BAYER));
        assertThat(range)
                .isEqualTo(new PreviewCommand(
                        Path.of("video.vf"), null, Path.of("frames"), 2, 4, 4, 3, FitMode.FIT, DitherMode.BAYER));
    }

    @Test
    void parsesHelpWhenEmptyOrFlagged() {
        assertThat(CommandParser.parse(new String[] {})).isEqualTo(new HelpCommand(""));
        assertThat(CommandParser.parse(new String[] {"--help"})).isEqualTo(new HelpCommand(""));
        assertThat(CommandParser.parse(new String[] {"help", "encode"})).isEqualTo(new HelpCommand("encode"));
    }

    @Test
    void refusesUnknownSubcommand() {
        assertThatThrownBy(() -> CommandParser.parse(new String[] {"unknown"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void supportsEndOfOptionsMarkerAndRejectsUnknownFlagsBeforeInput() {
        CliCommand parsed =
                CommandParser.parse(new String[] {"encode", "-o", "out.vf", "--size", "1x1", "--", "-version"});

        assertThat(parsed)
                .isEqualTo(new EncodeCommand(
                        "-version", Path.of("out.vf"), 1, 1, 20, FitMode.FIT, DitherMode.BAYER, 100, 0, false, null));
        assertThatThrownBy(() -> CommandParser.parse(
                        new String[] {"encode", "--bogus", "clip.mp4", "-o", "out.vf", "--size", "1x1"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesPreviewRangeWithSingleOutputFile() {
        assertThatThrownBy(() -> CommandParser.parse(
                        new String[] {"preview", "video.vf", "--from-frame", "1", "--to-frame", "3", "-o", "out.png"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void supportsEndOfOptionsMarkerInPreview() {
        CliCommand parsed = CommandParser.parse(new String[] {"preview", "-o", "out.png", "--", "-clip.vf"});

        assertThat(parsed)
                .isEqualTo(new PreviewCommand(
                        Path.of("-clip.vf"), Path.of("out.png"), null, 0, 0, 4, 3, FitMode.FIT, DitherMode.BAYER));
    }
}
