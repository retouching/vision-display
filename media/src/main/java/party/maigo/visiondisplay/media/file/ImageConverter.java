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

package party.maigo.visiondisplay.media.file;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.media.decode.DecodedImage;
import party.maigo.visiondisplay.media.decode.ImageDecoder;
import party.maigo.visiondisplay.media.dither.Ditherer;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;
import party.maigo.visiondisplay.media.scale.ImageScaler;

/**
 * Converts encoded image bytes into a tile-ordered {@link IndexedFrame} for a target screen size and palette.
 *
 * <p>Caches one {@link OklabPaletteTable} per palette hash (P9). Neither the encoded bytes nor any intermediate ARGB
 * buffers outlive {@link #convert}. Thread-safe.
 */
public final class ImageConverter {
    private static final int[] EMPTY_SCRATCH = new int[0];

    private final ImageDecoder decoder;
    private final Map<Long, OklabPaletteTable> paletteTables = new ConcurrentHashMap<>();

    /**
     * Creates an image converter backed by {@code decoder}.
     *
     * @param decoder the bounded image decoder
     */
    public ImageConverter(ImageDecoder decoder) {
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    /**
     * Decodes, scales, dithers and packs {@code bytes} into a tile-ordered {@link IndexedFrame}.
     *
     * @param bytes the encoded image bytes
     * @param options the fit, dithering and alpha options
     * @param columns target screen width in maps
     * @param rows target screen height in maps
     * @param palette the target map palette
     * @return the tile-ordered indexed frame
     */
    public IndexedFrame convert(byte[] bytes, RenderOptions options, int columns, int rows, MapPalette palette) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(palette, "palette");

        int targetWidth = Math.multiplyExact(columns, Canvas.MAP_SIZE);
        int targetHeight = Math.multiplyExact(rows, Canvas.MAP_SIZE);
        int pixelCount = Math.multiplyExact(targetWidth, targetHeight);

        DecodedImage decoded = decoder.decode(bytes, targetWidth, targetHeight);
        checkNotInterrupted();

        int[] scaled = new int[pixelCount];
        ImageScaler.scale(
                decoded.argb(),
                decoded.width(),
                decoded.height(),
                scaled,
                targetWidth,
                targetHeight,
                options.fitMode());
        checkNotInterrupted();

        byte[] tileOrder = quantizeToTileOrder(scaled, columns, rows, targetWidth, targetHeight, options, palette);

        return new IndexedFrame(columns, rows, tileOrder);
    }

    private byte[] quantizeToTileOrder(
            int[] scaled,
            int columns,
            int rows,
            int targetWidth,
            int targetHeight,
            RenderOptions options,
            MapPalette palette) {
        int pixelCount = Math.multiplyExact(targetWidth, targetHeight);
        OklabPaletteTable table = paletteTable(palette);
        byte[] screenRows = new byte[pixelCount];
        boolean errorDiffusion = options.ditherMode() == DitherMode.FLOYD_STEINBERG;
        int[] scratchA = errorDiffusion ? Ditherer.allocateErrorRow(targetWidth) : EMPTY_SCRATCH;
        int[] scratchB = errorDiffusion ? Ditherer.allocateErrorRow(targetWidth) : EMPTY_SCRATCH;

        Ditherer.dither(scaled, targetWidth, targetHeight, options, table, screenRows, scratchA, scratchB);
        checkNotInterrupted();

        byte[] tileOrder = new byte[pixelCount];
        Canvas.fromScreenRows(screenRows, columns, rows, tileOrder);

        return tileOrder;
    }

    /**
     * Returns the cached {@link OklabPaletteTable} for {@code palette}, building it once per palette hash (P9).
     *
     * @param palette the target map palette
     * @return the cached palette lookup table
     */
    public OklabPaletteTable paletteTable(MapPalette palette) {
        Objects.requireNonNull(palette, "palette");
        long hash = palette.hash();
        OklabPaletteTable existing = paletteTables.get(hash);

        if (existing != null) {
            return existing;
        }

        OklabPaletteTable built = OklabPaletteTable.from(palette);
        OklabPaletteTable raced = paletteTables.putIfAbsent(hash, built);

        return raced != null ? raced : built;
    }

    private static void checkNotInterrupted() {
        if (Thread.interrupted()) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("image conversion interrupted");
        }
    }
}
