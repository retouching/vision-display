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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Confines command and persisted-screen media file paths strictly inside the plugin {@code media/} directory (S8).
 */
public final class MediaPaths {
    private MediaPaths() {}

    /**
     * Performs step 1 of S8 without touching disk: ensures {@code argument} is a non-empty relative path with no
     * parent-directory ({@code ..}) segment, backslash or null character.
     *
     * @param argument the user-supplied relative file path
     * @return the validated relative path
     * @throws SourceRefusedException if the path is invalid or escapes {@code media/}
     */
    public static Path validateRelativePath(String argument) {
        Objects.requireNonNull(argument, "argument");

        if (argument.isBlank() || argument.indexOf('\0') >= 0 || argument.indexOf('\\') >= 0) {
            throw new SourceRefusedException("media file refused: not a valid file name");
        }

        Path path;
        try {
            path = Path.of(argument);
        } catch (InvalidPathException invalid) {
            throw new SourceRefusedException("media file refused: not a valid file name", invalid);
        }

        if (path.isAbsolute() || path.getRoot() != null || containsParent(path)) {
            throw new SourceRefusedException("media file refused: outside the media folder");
        }

        return path;
    }

    /**
     * Performs both steps of S8 off the server thread: validates the text, resolves real paths on disk, rejects
     * symbolic links escaping {@code mediaRoot} and requires a regular file.
     *
     * @param mediaRoot the plugin {@code media/} directory
     * @param argument the user-supplied relative file path
     * @return the canonical real path to open
     * @throws SourceRefusedException if the file is missing, not a regular file, or outside {@code mediaRoot}
     */
    public static Path confine(Path mediaRoot, String argument) {
        Objects.requireNonNull(mediaRoot, "mediaRoot");

        Path relative = validateRelativePath(argument);

        try {
            Path root = mediaRoot.toRealPath();
            Path real = root.resolve(relative).toRealPath();

            if (!real.startsWith(root) || !Files.isRegularFile(real)) {
                throw new SourceRefusedException("media file refused: not a file of the media folder");
            }

            return real;
        } catch (IOException missing) {
            throw new SourceRefusedException("media file refused: no such file", missing);
        }
    }

    private static boolean containsParent(Path path) {
        for (Path segment : path) {
            if ("..".equals(segment.toString())) {
                return true;
            }
        }

        return false;
    }
}
