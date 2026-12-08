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

package party.maigo.visiondisplay.media.custom;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.CustomSource;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

/**
 * Resolves {@link CustomSource} instances into pushed providers whose {@code FrameProducer} runs on the shared
 * virtual-thread I/O executor and whose {@code BufferedImage} conversions run on the shared bounded media CPU pool
 * (L3, P1, P4, P7, P8, P9).
 *
 * <p>Caches one {@link OklabPaletteTable} per palette hash and tracks active providers so {@link #stop()} closes every
 * running producer cleanly before the shared executors shut down. Thread-safe.
 */
public final class CustomSourceResolver implements SourceResolver {
    private final Executor ioExecutor;
    private final Executor mediaExecutor;
    private final System.Logger logger;
    private final Map<Long, OklabPaletteTable> paletteTables = new ConcurrentHashMap<>();
    private final Set<CustomFrameProvider> activeProviders = ConcurrentHashMap.newKeySet();
    private volatile boolean stopped;

    /**
     * Creates a {@code CustomSourceResolver} sharing the engine's virtual-thread I/O executor and bounded media pool.
     *
     * @param ioExecutor shared virtual-thread executor ({@code VisionDisplay-io-<n>}) running producers
     * @param mediaExecutor shared bounded CPU pool ({@code VisionDisplay-media-<n>}) running image conversions
     * @param logger injected logger
     */
    public CustomSourceResolver(Executor ioExecutor, Executor mediaExecutor, System.Logger logger) {
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public boolean supports(ContentSource source) {
        Objects.requireNonNull(source, "source");

        return source instanceof CustomSource;
    }

    @Override
    public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");

        if (!(source instanceof CustomSource customSource)) {
            throw new IllegalArgumentException(
                    "CustomSourceResolver does not support " + source.getClass().getSimpleName());
        }

        if (stopped) {
            return CompletableFuture.failedFuture(new SourceLoadException("custom source cancelled: resolver stopped"));
        }

        MapPalette palette = context.palette();
        OklabPaletteTable paletteTable = paletteTable(palette);
        var provider = new CustomFrameProvider(
                customSource.producer(),
                context.layout(),
                palette,
                paletteTable,
                ioExecutor,
                mediaExecutor,
                activeProviders::remove,
                logger);

        activeProviders.add(provider);

        if (stopped) {
            provider.close();
            return CompletableFuture.failedFuture(new SourceLoadException("custom source cancelled: resolver stopped"));
        }

        return CompletableFuture.completedFuture(provider);
    }

    /** Stops all active custom frame providers and prevents new resolutions (P8). */
    public void stop() {
        stopped = true;

        for (CustomFrameProvider provider : List.copyOf(activeProviders)) {
            provider.close();
        }

        paletteTables.clear();
    }

    private OklabPaletteTable paletteTable(MapPalette palette) {
        long hash = palette.hash();
        OklabPaletteTable existing = paletteTables.get(hash);

        if (existing != null) {
            return existing;
        }

        OklabPaletteTable built = OklabPaletteTable.from(palette);
        OklabPaletteTable raced = paletteTables.putIfAbsent(hash, built);

        return raced != null ? raced : built;
    }
}
