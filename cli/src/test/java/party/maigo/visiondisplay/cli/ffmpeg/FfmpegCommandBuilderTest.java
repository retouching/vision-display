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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.source.FitMode;

final class FfmpegCommandBuilderTest {
    @Test
    void buildsHardenedCommandWithoutShell(@TempDir Path tempDir) throws IOException {
        Path video = Files.write(tempDir.resolve("sample.mp4"), new byte[] {0});
        Path ffmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();

        List<String> command = FfmpegCommandBuilder.build(ffmpeg, video.toString(), 512, 384, 20, FitMode.FILL);

        assertThat(command)
                .containsExactly(
                        ffmpeg.toString(),
                        "-nostdin",
                        "-hide_banner",
                        "-loglevel",
                        "error",
                        "-protocol_whitelist",
                        "file",
                        "-format_whitelist",
                        "mp4,mov,matroska,webm,avi,ogg,gif,image2,mpegts",
                        "-i",
                        "file:" + video.toAbsolutePath().normalize(),
                        "-vf",
                        "scale=512:384:force_original_aspect_ratio=increase,crop=512:384",
                        "-r",
                        "20",
                        "-f",
                        "rawvideo",
                        "-pix_fmt",
                        "rgb24",
                        "pipe:1");
        assertThat(command).doesNotContain("sh", "bash", "cmd", "-c", "/c");
    }

    @Test
    void prefixesLocalFileNamedLikeAFlagWithFileProtocol(@TempDir Path tempDir) throws IOException {
        Path tricky = Files.write(tempDir.resolve("-version"), new byte[] {0});
        Path ffmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();

        List<String> command = FfmpegCommandBuilder.build(ffmpeg, tricky.toString(), 128, 128, 10, FitMode.STRETCH);

        int inputIndex = command.indexOf("-i");
        assertThat(inputIndex).isGreaterThan(0);
        assertThat(command.get(inputIndex + 1))
                .isEqualTo("file:" + tricky.toAbsolutePath().normalize());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://host/x", "https://example.com/v.mp4", "concat:a|b", "file:/etc/passwd", "pipe:0"})
    void refusesNonLocalOrProtocolPrefixedInputs(String hostileInput) {
        Path ffmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();

        assertThatThrownBy(() -> FfmpegCommandBuilder.build(ffmpeg, hostileInput, 128, 128, 20, FitMode.FIT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesMissingInputFileAndRelativeFfmpegBinary(@TempDir Path tempDir) throws IOException {
        Path video = Files.write(tempDir.resolve("clip.mp4"), new byte[] {0});
        Path ffmpeg = Path.of("/usr/bin/ffmpeg").toAbsolutePath().normalize();

        assertThatThrownBy(() -> FfmpegCommandBuilder.build(
                        ffmpeg, tempDir.resolve("missing.mp4").toString(), 128, 128, 20, FitMode.FIT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        FfmpegCommandBuilder.build(Path.of("ffmpeg"), video.toString(), 128, 128, 20, FitMode.FIT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void locatesFfmpegExecutableFromPathEntries(@TempDir Path tempDir) throws IOException {
        Path binDir = Files.createDirectory(tempDir.resolve("bin"));
        Path binary = Files.writeString(binDir.resolve("ffmpeg"), "#!/bin/sh\n");
        Files.setPosixFilePermissions(
                binary,
                Set.of(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE));

        Path found = FfmpegLocator.locateInPath(binDir.toString(), ":", false);

        assertThat(found).isEqualTo(binary.toAbsolutePath().normalize());
        assertThat(found.isAbsolute()).isTrue();
    }

    @Test
    void reportsInstallHintWhenFfmpegIsNotOnPath(@TempDir Path tempDir) {
        assertThatThrownBy(() -> FfmpegLocator.locateInPath(tempDir.toString(), ":", false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FFmpeg")
                .hasMessageContaining("--ffmpeg");
    }
}
