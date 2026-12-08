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
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Locates the FFmpeg executable as an absolute path without relying on a bare process name (S10). */
public final class FfmpegLocator {
    private FfmpegLocator() {}

    /**
     * Resolves {@code explicitPath} when given, or searches {@code PATH} for an executable FFmpeg binary.
     *
     * @param explicitPath optional path passed through {@code --ffmpeg}
     * @return absolute normalized path to the FFmpeg binary
     * @throws IllegalArgumentException if {@code explicitPath} does not point to an executable regular file
     * @throws IllegalStateException if FFmpeg cannot be found on {@code PATH}
     */
    public static Path locate(@Nullable Path explicitPath) {
        if (explicitPath != null) {
            Path resolved = explicitPath.toAbsolutePath().normalize();
            if (!Files.isRegularFile(resolved) || !Files.isExecutable(resolved)) {
                throw new IllegalArgumentException(
                        "ffmpeg binary refused: not an executable regular file (" + resolved + ")");
            }

            return resolved;
        }

        String pathEnv = System.getenv("PATH");
        String separator = System.getProperty("path.separator", ":");
        boolean windows =
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

        return locateInPath(pathEnv != null ? pathEnv : "", separator, windows);
    }

    static Path locateInPath(String pathEnv, String pathSeparator, boolean windows) {
        String binaryName = windows ? "ffmpeg.exe" : "ffmpeg";

        if (!pathEnv.isEmpty()) {
            String[] entries = pathEnv.split(Pattern.quote(pathSeparator), -1);
            for (String rawEntry : entries) {
                if (rawEntry.isBlank()) {
                    continue;
                }

                Path candidate = resolveCandidate(rawEntry, binaryName);
                if (candidate != null && Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return candidate;
                }
            }
        }

        throw new IllegalStateException(
                "FFmpeg not found on PATH; install FFmpeg (https://ffmpeg.org/download.html) or pass --ffmpeg <path>");
    }

    private static @Nullable Path resolveCandidate(String rawDir, String binaryName) {
        try {
            return Path.of(rawDir).resolve(binaryName).toAbsolutePath().normalize();
        } catch (InvalidPathException ignored) {
            return null;
        }
    }
}
