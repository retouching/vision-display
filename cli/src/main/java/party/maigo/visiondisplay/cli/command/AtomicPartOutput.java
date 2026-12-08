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

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;

/**
 * Manages atomic {@code <output>.part} output with automatic cleanup on failure and JVM shutdown hook on interruption
 * (S10).
 */
final class AtomicPartOutput implements AutoCloseable {
    private final Path targetPath;
    private final Path partPath;
    private final AtomicBoolean committed = new AtomicBoolean();
    private final AtomicReference<@Nullable AutoCloseable> activeResource = new AtomicReference<>();
    private final Thread shutdownHook;

    AtomicPartOutput(Path targetPath) throws IOException {
        this.targetPath = Objects.requireNonNull(targetPath, "targetPath")
                .toAbsolutePath()
                .normalize();
        Path parent = this.targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path fileName = Objects.requireNonNull(this.targetPath.getFileName(), "target file name");
        this.partPath = this.targetPath.resolveSibling(fileName + ".part");
        this.shutdownHook = new Thread(this::cleanupOnShutdown, "vd-cli-part-cleanup");
        Runtime.getRuntime().addShutdownHook(this.shutdownHook);
    }

    Path partPath() {
        return partPath;
    }

    void attachResource(@Nullable AutoCloseable resource) {
        activeResource.set(resource);
    }

    void commit() throws IOException {
        try {
            Files.move(partPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(partPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
        }

        committed.set(true);
        removeShutdownHookQuietly();
    }

    @Override
    public void close() {
        activeResource.set(null);
        removeShutdownHookQuietly();

        if (!committed.get()) {
            deletePartQuietly();
        }
    }

    private void cleanupOnShutdown() {
        AutoCloseable resource = activeResource.getAndSet(null);
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception ignored) {
                // Best-effort process termination during JVM shutdown.
            }
        }

        if (!committed.get()) {
            deletePartQuietly();
        }
    }

    private void deletePartQuietly() {
        try {
            Files.deleteIfExists(partPath);
        } catch (IOException ignored) {
            // Best-effort cleanup of partial output file.
        }
    }

    private void removeShutdownHookQuietly() {
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException ignored) {
            // JVM shutdown is already in progress.
        }
    }
}
