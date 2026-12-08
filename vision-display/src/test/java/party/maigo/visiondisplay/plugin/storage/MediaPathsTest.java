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

package party.maigo.visiondisplay.plugin.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

final class MediaPathsTest {
    @Test
    void confinesRelativeRegularFileInsideMediaFolder(@TempDir Path tempDir) throws IOException {
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        Path subDir = Files.createDirectory(mediaRoot.resolve("banners"));
        Path target = Files.writeString(subDir.resolve("welcome.png"), "png");

        Path confined = MediaPaths.confine(mediaRoot, "banners/welcome.png");

        assertThat(confined).isEqualTo(target.toRealPath());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"../secret.png", "sub/../../secret.png", "/etc/passwd", "a\\..\\b.png", "", "   ", "a\0b.png"})
    void refusesTraversalAbsoluteAndInvalidPathsBeforeTouchingDisk(String argument, @TempDir Path tempDir)
            throws IOException {
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));

        assertThatThrownBy(() -> MediaPaths.confine(mediaRoot, argument))
                .isInstanceOf(SourceRefusedException.class)
                .hasMessageNotContaining(tempDir.toString());
    }

    @Test
    void refusesDirectoryAndMissingFile(@TempDir Path tempDir) throws IOException {
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        Files.createDirectory(mediaRoot.resolve("folder"));

        assertThatThrownBy(() -> MediaPaths.confine(mediaRoot, "folder"))
                .isInstanceOf(SourceRefusedException.class)
                .hasMessageNotContaining(tempDir.toString());

        assertThatThrownBy(() -> MediaPaths.confine(mediaRoot, "missing.png"))
                .isInstanceOf(SourceRefusedException.class)
                .hasMessageNotContaining(tempDir.toString());
    }

    @Test
    void refusesSymbolicLinkThatEscapesMediaFolder(@TempDir Path tempDir) throws IOException {
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        Path outside = Files.writeString(tempDir.resolve("outside.png"), "secret");
        Path link = mediaRoot.resolve("escape.png");

        try {
            Files.createSymbolicLink(link, outside);
        } catch (IOException | UnsupportedOperationException unsupported) {
            assumeTrue(false, "symbolic links not supported on this environment");
        }

        assertThatThrownBy(() -> MediaPaths.confine(mediaRoot, "escape.png"))
                .isInstanceOf(SourceRefusedException.class)
                .hasMessageNotContaining(tempDir.toString());
    }
}
