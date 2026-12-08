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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * In-memory snapshot of relative file names inside {@code media/} for command tab completion.
 *
 * <p>Tab completion reads the volatile snapshot without touching disk; refreshes run on the virtual-thread I/O
 * executor and are capped at {@link #MAX_ENTRIES} entries (P1).
 */
public final class MediaFileIndex {
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_DEPTH = 4;

    private volatile List<String> entries = List.of();

    /** Creates an empty media file index. */
    public MediaFileIndex() {}

    /**
     * Returns the current snapshot of relative media file names without touching disk.
     *
     * @return immutable list of relative file paths
     */
    public List<String> entries() {
        return entries;
    }

    /**
     * Refreshes the snapshot off the server thread by walking {@code mediaRoot}.
     *
     * @param mediaRoot the plugin {@code media/} folder
     * @param ioExecutor the virtual-thread I/O executor
     * @param logger the plugin logger
     */
    public void refreshAsync(Path mediaRoot, Executor ioExecutor, System.Logger logger) {
        Objects.requireNonNull(mediaRoot, "mediaRoot");
        Objects.requireNonNull(ioExecutor, "ioExecutor");
        Objects.requireNonNull(logger, "logger");

        ioExecutor.execute(() -> refresh(mediaRoot, logger));
    }

    private void refresh(Path mediaRoot, System.Logger logger) {
        if (!Files.isDirectory(mediaRoot)) {
            entries = List.of();
            return;
        }

        try {
            Path root = mediaRoot.toRealPath();
            List<String> found = new ArrayList<>();

            try (Stream<Path> stream = Files.walk(root, MAX_DEPTH)) {
                stream.filter(Files::isRegularFile).limit(MAX_ENTRIES).forEach(file -> {
                    Path relative = root.relativize(file);
                    found.add(relative.toString().replace('\\', '/'));
                });
            }

            Collections.sort(found);
            entries = List.copyOf(found);
        } catch (IOException | UncheckedIOException failure) {
            logger.log(System.Logger.Level.DEBUG, "Could not scan media folder for tab completion", failure);
        }
    }
}
