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

package party.maigo.visiondisplay.media.gif;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.media.dither.Ditherer;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;
import party.maigo.visiondisplay.media.scale.ImageScaler;

/**
 * Decodes animated GIFs frame by frame in memory, respecting GIF canvas disposal methods, enforcing frame-count and
 * pixel-dimension limits, and storing frames as 16x16 tile deltas bounded by per-animation and shared memory budgets
 * (P10, P17, S5, S6, S17).
 *
 * <p>Thread-safe: holds immutable limits, a shared {@link MemoryBudget} and a palette table provider.
 */
public final class GifDecoder {
    private static final long DEFAULT_FRAME_DELAY_NANOS = 100_000_000L;
    private static final long MIN_FRAME_DELAY_NANOS = 20_000_000L;
    private static final long CENTISECOND_NANOS = 10_000_000L;
    private static final Duration DEFAULT_PERMIT_TIMEOUT = Duration.ofSeconds(10);
    private static final int[] EMPTY_SCRATCH = new int[0];

    private final int maxImagePixels;
    private final int maxGifFrames;
    private final long maxAnimationMemoryBytes;
    private final MemoryBudget sharedBudget;
    private final @Nullable Semaphore decodePermits;
    private final Duration permitTimeout;
    private final Function<MapPalette, OklabPaletteTable> paletteTableProvider;

    /**
     * Creates a GIF decoder enforcing {@code maxImagePixels}, {@code maxGifFrames}, {@code maxAnimationMemoryBytes} and
     * {@code sharedBudget} without a concurrent-pixel semaphore.
     *
     * @param maxImagePixels maximum {@code width * height} allowed per frame (S6)
     * @param maxGifFrames maximum number of frames allowed before refusing with {@link SourceRefusedException} (S6)
     * @param maxAnimationMemoryBytes maximum delta bytes allowed for one animation (S17)
     * @param sharedBudget shared byte budget across all decoded animations and caches (S17)
     */
    public GifDecoder(int maxImagePixels, int maxGifFrames, long maxAnimationMemoryBytes, MemoryBudget sharedBudget) {
        this(
                maxImagePixels,
                maxGifFrames,
                maxAnimationMemoryBytes,
                sharedBudget,
                null,
                DEFAULT_PERMIT_TIMEOUT,
                localPaletteTableCache());
    }

    /**
     * Creates a GIF decoder enforcing {@code maxImagePixels}, {@code maxGifFrames}, {@code maxAnimationMemoryBytes},
     * {@code sharedBudget} and acquiring transient pixel permits from {@code decodePermits} (P18, S17).
     *
     * @param maxImagePixels maximum {@code width * height} allowed per frame (S6)
     * @param maxGifFrames maximum number of frames allowed before refusing with {@link SourceRefusedException} (S6)
     * @param maxAnimationMemoryBytes maximum delta bytes allowed for one animation (S17)
     * @param sharedBudget shared byte budget across all decoded animations and caches (S17)
     * @param decodePermits optional shared semaphore of concurrent pixel permits (P18)
     */
    public GifDecoder(
            int maxImagePixels,
            int maxGifFrames,
            long maxAnimationMemoryBytes,
            MemoryBudget sharedBudget,
            @Nullable Semaphore decodePermits) {
        this(
                maxImagePixels,
                maxGifFrames,
                maxAnimationMemoryBytes,
                sharedBudget,
                decodePermits,
                DEFAULT_PERMIT_TIMEOUT,
                localPaletteTableCache());
    }

    /**
     * Creates a GIF decoder sharing both {@code sharedBudget} and {@code paletteTableProvider} with the rest of the
     * media pipeline (P9, P18, S17).
     *
     * @param maxImagePixels maximum {@code width * height} allowed per frame (S6)
     * @param maxGifFrames maximum number of frames allowed before refusing with {@link SourceRefusedException} (S6)
     * @param maxAnimationMemoryBytes maximum delta bytes allowed for one animation (S17)
     * @param sharedBudget shared byte budget across all decoded animations and caches (S17)
     * @param decodePermits optional shared semaphore of concurrent pixel permits (P18)
     * @param paletteTableProvider shared cached lookup of {@link OklabPaletteTable} per palette
     */
    public GifDecoder(
            int maxImagePixels,
            int maxGifFrames,
            long maxAnimationMemoryBytes,
            MemoryBudget sharedBudget,
            @Nullable Semaphore decodePermits,
            Function<MapPalette, OklabPaletteTable> paletteTableProvider) {
        this(
                maxImagePixels,
                maxGifFrames,
                maxAnimationMemoryBytes,
                sharedBudget,
                decodePermits,
                DEFAULT_PERMIT_TIMEOUT,
                paletteTableProvider);
    }

    GifDecoder(
            int maxImagePixels,
            int maxGifFrames,
            long maxAnimationMemoryBytes,
            MemoryBudget sharedBudget,
            @Nullable Semaphore decodePermits,
            Duration permitTimeout) {
        this(
                maxImagePixels,
                maxGifFrames,
                maxAnimationMemoryBytes,
                sharedBudget,
                decodePermits,
                permitTimeout,
                localPaletteTableCache());
    }

    private GifDecoder(
            int maxImagePixels,
            int maxGifFrames,
            long maxAnimationMemoryBytes,
            MemoryBudget sharedBudget,
            @Nullable Semaphore decodePermits,
            Duration permitTimeout,
            Function<MapPalette, OklabPaletteTable> paletteTableProvider) {
        if (maxImagePixels < 1) {
            throw new IllegalArgumentException("maxImagePixels must be positive: " + maxImagePixels);
        }
        if (maxGifFrames < 1) {
            throw new IllegalArgumentException("maxGifFrames must be positive: " + maxGifFrames);
        }
        if (maxAnimationMemoryBytes < 1L) {
            throw new IllegalArgumentException("maxAnimationMemoryBytes must be positive: " + maxAnimationMemoryBytes);
        }

        this.maxImagePixels = maxImagePixels;
        this.maxGifFrames = maxGifFrames;
        this.maxAnimationMemoryBytes = maxAnimationMemoryBytes;
        this.sharedBudget = Objects.requireNonNull(sharedBudget, "sharedBudget");
        this.decodePermits = decodePermits;
        this.permitTimeout = Objects.requireNonNull(permitTimeout, "permitTimeout");
        this.paletteTableProvider = Objects.requireNonNull(paletteTableProvider, "paletteTableProvider");
    }

    /**
     * Returns whether {@code bytes} start with the GIF87a or GIF89a magic signature (S5).
     *
     * @param bytes raw file bytes
     * @return {@code true} if the magic bytes identify a GIF
     */
    public static boolean isGif(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");

        return bytes.length >= 6
                && bytes[0] == 'G'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9')
                && bytes[5] == 'a';
    }

    /**
     * Decodes a GIF byte array into delta-stored frames for a {@code columns x rows} screen.
     *
     * @param bytes raw GIF bytes
     * @param options fit, dither and alpha options
     * @param columns screen width in maps
     * @param rows screen height in maps
     * @param palette active map palette
     * @return the decoded delta-stored GIF
     * @throws SourceRefusedException if dimensions, frame count or memory budgets are exceeded
     * @throws SourceLoadException if the GIF cannot be decoded
     */
    public DecodedGif decode(byte[] bytes, RenderOptions options, int columns, int rows, MapPalette palette) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(palette, "palette");

        if (!isGif(bytes)) {
            throw new SourceRefusedException("gif refused: invalid magic bytes");
        }

        int mapCount = Math.multiplyExact(columns, rows);
        int targetWidth = Math.multiplyExact(columns, Canvas.MAP_SIZE);
        int targetHeight = Math.multiplyExact(rows, Canvas.MAP_SIZE);
        int targetPixels = Math.multiplyExact(targetWidth, targetHeight);
        OklabPaletteTable table = paletteTable(palette);

        ImageReader reader = createGifReader();
        long reservedBytes = 0L;
        int acquiredPermits = 0;

        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, false);

            int[] logicalSize = readLogicalScreenSize(reader);
            int canvasWidth = logicalSize != null ? logicalSize[0] : reader.getWidth(0);
            int canvasHeight = logicalSize != null ? logicalSize[1] : reader.getHeight(0);
            validateDimensions(canvasWidth, canvasHeight);

            int canvasPixels = Math.multiplyExact(canvasWidth, canvasHeight);
            acquiredPermits = acquirePermits(canvasPixels);
            int[] argbCanvas = new int[canvasPixels];
            int[] previousCanvas = null;
            int[] scaledScratch = new int[targetPixels];
            byte[] screenRowsScratch = new byte[targetPixels];
            byte[] currentTileOrder = new byte[targetPixels];
            byte[] firstTileOrder = new byte[targetPixels];
            byte[] previousTileOrder = new byte[targetPixels];
            boolean errorDiffusion = options.ditherMode() == DitherMode.FLOYD_STEINBERG;
            int[] errA = errorDiffusion ? Ditherer.allocateErrorRow(targetWidth) : EMPTY_SCRATCH;
            int[] errB = errorDiffusion ? Ditherer.allocateErrorRow(targetWidth) : EMPTY_SCRATCH;

            List<DecodedGif.Delta> deltas = new ArrayList<>();
            List<Long> endTimestamps = new ArrayList<>();
            long cumulativeNanos = 0L;

            for (int frameIdx = 0; ; frameIdx++) {
                checkNotInterrupted();

                int frameWidth;
                int frameHeight;
                try {
                    frameWidth = reader.getWidth(frameIdx);
                    frameHeight = reader.getHeight(frameIdx);
                } catch (IndexOutOfBoundsException endOfSequence) {
                    break;
                }

                if (frameIdx >= maxGifFrames) {
                    throw new SourceRefusedException("gif refused: exceeds limit of " + maxGifFrames + " frames");
                }

                validateDimensions(frameWidth, frameHeight);
                FrameMeta meta = readFrameMeta(reader, frameIdx, frameWidth, frameHeight);
                BufferedImage frameImage = reader.read(frameIdx);
                if (frameImage == null) {
                    throw new SourceLoadException("gif unreadable: decoder returned no image at frame " + frameIdx);
                }

                if ("restoreToPrevious".equals(meta.disposalMethod)) {
                    if (previousCanvas == null) {
                        acquiredPermits = Math.addExact(acquiredPermits, acquirePermits(canvasPixels));
                        previousCanvas = new int[canvasPixels];
                    }
                    System.arraycopy(argbCanvas, 0, previousCanvas, 0, canvasPixels);
                }

                compositeFrame(frameImage, meta.left, meta.top, argbCanvas, canvasWidth, canvasHeight);

                ImageScaler.scale(
                        argbCanvas,
                        canvasWidth,
                        canvasHeight,
                        scaledScratch,
                        targetWidth,
                        targetHeight,
                        options.fitMode());
                Ditherer.dither(
                        scaledScratch, targetWidth, targetHeight, options, table, screenRowsScratch, errA, errB);
                Canvas.fromScreenRows(screenRowsScratch, columns, rows, currentTileOrder);

                DecodedGif.Delta delta = frameIdx == 0
                        ? fullFrameDelta(currentTileOrder, mapCount)
                        : diffDelta(previousTileOrder, currentTileOrder, mapCount);
                reservedBytes = reserveFrameBytes(reservedBytes, delta.byteSize());
                deltas.add(delta);

                if (frameIdx == 0) {
                    System.arraycopy(currentTileOrder, 0, firstTileOrder, 0, targetPixels);
                }
                System.arraycopy(currentTileOrder, 0, previousTileOrder, 0, targetPixels);

                cumulativeNanos = Math.addExact(cumulativeNanos, meta.delayNanos);
                endTimestamps.add(cumulativeNanos);

                applyDisposal(argbCanvas, previousCanvas, canvasWidth, canvasHeight, meta);
            }

            if (deltas.isEmpty()) {
                throw new SourceLoadException("gif unreadable: no frames found");
            }

            DecodedGif.Delta wrapDelta = deltas.size() == 1
                    ? new DecodedGif.Delta(new long[mapCount], new byte[0])
                    : diffDelta(previousTileOrder, firstTileOrder, mapCount);
            reservedBytes = reserveFrameBytes(reservedBytes, wrapDelta.byteSize());

            long[] endArray = new long[endTimestamps.size()];
            for (int i = 0; i < endArray.length; i++) {
                endArray[i] = endTimestamps.get(i);
            }

            return new DecodedGif(
                    columns,
                    rows,
                    deltas.toArray(DecodedGif.Delta[]::new),
                    wrapDelta,
                    endArray,
                    cumulativeNanos,
                    reservedBytes,
                    sharedBudget);
        } catch (VisionDisplayException refusal) {
            sharedBudget.release(reservedBytes);
            throw refusal;
        } catch (IOException | RuntimeException broken) {
            sharedBudget.release(reservedBytes);
            throw new SourceLoadException("gif unreadable: decoding failed", broken);
        } finally {
            reader.dispose();
            releasePermits(acquiredPermits);
        }
    }

    private int acquirePermits(int pixelCount) {
        if (decodePermits == null) {
            return 0;
        }

        try {
            if (!decodePermits.tryAcquire(pixelCount, permitTimeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new SourceLoadException("gif load timed out: decode memory budget busy");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("gif load interrupted while waiting for decode budget", interrupted);
        }

        return pixelCount;
    }

    private void releasePermits(int permits) {
        if (decodePermits != null && permits > 0) {
            decodePermits.release(permits);
        }
    }

    private long reserveFrameBytes(long currentAnimationBytes, long deltaBytes) {
        long nextAnimBytes = Math.addExact(currentAnimationBytes, deltaBytes);
        if (nextAnimBytes > maxAnimationMemoryBytes) {
            throw new SourceRefusedException("gif refused: decoded delta size " + nextAnimBytes
                    + " exceeds animation budget " + maxAnimationMemoryBytes);
        }

        sharedBudget.acquireOrThrow(deltaBytes, "animation refused");

        return nextAnimBytes;
    }

    private void validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new SourceRefusedException("gif refused: invalid dimensions " + width + "x" + height);
        }

        long pixels = Math.multiplyExact((long) width, (long) height);
        if (pixels > maxImagePixels) {
            throw new SourceRefusedException(
                    "gif refused: " + width + "x" + height + " exceeds limit of " + maxImagePixels + " pixels");
        }
    }

    private OklabPaletteTable paletteTable(MapPalette palette) {
        return paletteTableProvider.apply(palette);
    }

    private static Function<MapPalette, OklabPaletteTable> localPaletteTableCache() {
        Map<Long, OklabPaletteTable> cache = new ConcurrentHashMap<>();
        return palette -> {
            long hash = palette.hash();
            OklabPaletteTable existing = cache.get(hash);
            if (existing != null) {
                return existing;
            }

            OklabPaletteTable built = OklabPaletteTable.from(palette);
            OklabPaletteTable raced = cache.putIfAbsent(hash, built);

            return raced != null ? raced : built;
        };
    }

    private static DecodedGif.Delta fullFrameDelta(byte[] tileOrder, int mapCount) {
        long[] masks = new long[mapCount];
        Arrays.fill(masks, -1L);
        byte[] copy = Arrays.copyOf(tileOrder, tileOrder.length);

        return new DecodedGif.Delta(masks, copy);
    }

    private static DecodedGif.Delta diffDelta(byte[] prev, byte[] curr, int mapCount) {
        long[] masks = new long[mapCount];
        int changedTiles = 0;

        for (int map = 0; map < mapCount; map++) {
            long mask = 0L;
            int mapOffset = map * Canvas.MAP_BYTES;

            for (int tile = 0; tile < Canvas.TILES_PER_MAP; tile++) {
                int from = mapOffset + tile * Canvas.TILE_BYTES;
                int to = from + Canvas.TILE_BYTES;
                if (Arrays.mismatch(prev, from, to, curr, from, to) >= 0) {
                    mask |= 1L << tile;
                }
            }

            masks[map] = mask;
            changedTiles += Long.bitCount(mask);
        }

        byte[] packed = new byte[Math.multiplyExact(changedTiles, Canvas.TILE_BYTES)];
        int destOffset = 0;

        for (int map = 0; map < mapCount; map++) {
            long mask = masks[map];
            int mapOffset = map * Canvas.MAP_BYTES;

            while (mask != 0L) {
                int tile = Long.numberOfTrailingZeros(mask);
                System.arraycopy(curr, mapOffset + tile * Canvas.TILE_BYTES, packed, destOffset, Canvas.TILE_BYTES);
                destOffset += Canvas.TILE_BYTES;
                mask &= mask - 1L;
            }
        }

        return new DecodedGif.Delta(masks, packed);
    }

    private static void compositeFrame(
            BufferedImage frame, int left, int top, int[] canvas, int canvasWidth, int canvasHeight) {
        int fw = frame.getWidth();
        int fh = frame.getHeight();
        int[] row = new int[fw];

        for (int y = 0; y < fh; y++) {
            int destY = top + y;
            if (destY < 0 || destY >= canvasHeight) {
                continue;
            }

            frame.getRGB(0, y, fw, 1, row, 0, fw);
            int destRowBase = destY * canvasWidth;

            for (int x = 0; x < fw; x++) {
                int destX = left + x;
                if (destX < 0 || destX >= canvasWidth) {
                    continue;
                }

                int pixel = row[x];
                if ((pixel >>> 24) != 0) {
                    canvas[destRowBase + destX] = pixel;
                }
            }
        }
    }

    private static void applyDisposal(
            int[] canvas, int @Nullable [] previousCanvas, int canvasWidth, int canvasHeight, FrameMeta meta) {
        if ("restoreToBackgroundColor".equals(meta.disposalMethod)) {
            int maxY = Math.min(canvasHeight, meta.top + meta.height);
            int maxX = Math.min(canvasWidth, meta.left + meta.width);

            for (int y = Math.max(0, meta.top); y < maxY; y++) {
                int rowBase = y * canvasWidth;
                for (int x = Math.max(0, meta.left); x < maxX; x++) {
                    canvas[rowBase + x] = 0;
                }
            }
        } else if ("restoreToPrevious".equals(meta.disposalMethod) && previousCanvas != null) {
            System.arraycopy(previousCanvas, 0, canvas, 0, canvas.length);
        }
    }

    private static int @Nullable [] readLogicalScreenSize(ImageReader reader) {
        try {
            IIOMetadata streamMeta = reader.getStreamMetadata();
            if (streamMeta == null) {
                return null;
            }

            Node root = streamMeta.getAsTree(streamMeta.getNativeMetadataFormatName());
            Node lsd = findChild(root, "LogicalScreenDescriptor");
            if (lsd == null) {
                return null;
            }

            int w = readIntAttr(lsd, "logicalScreenWidth", 0);
            int h = readIntAttr(lsd, "logicalScreenHeight", 0);

            return w > 0 && h > 0 ? new int[] {w, h} : null;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static FrameMeta readFrameMeta(ImageReader reader, int frameIndex, int fallbackWidth, int fallbackHeight) {
        int left = 0;
        int top = 0;
        int width = fallbackWidth;
        int height = fallbackHeight;
        long delayNanos = DEFAULT_FRAME_DELAY_NANOS;
        String disposal = "none";

        try {
            IIOMetadata meta = reader.getImageMetadata(frameIndex);
            if (meta != null) {
                Node root = meta.getAsTree(meta.getNativeMetadataFormatName());
                Node desc = findChild(root, "ImageDescriptor");
                if (desc != null) {
                    left = readIntAttr(desc, "imageLeftPosition", 0);
                    top = readIntAttr(desc, "imageTopPosition", 0);
                    width = readIntAttr(desc, "imageWidth", fallbackWidth);
                    height = readIntAttr(desc, "imageHeight", fallbackHeight);
                }

                Node gce = findChild(root, "GraphicControlExtension");
                if (gce != null) {
                    int delayCs = readIntAttr(gce, "delayTime", 0);
                    if (delayCs > 0) {
                        delayNanos = Math.max(MIN_FRAME_DELAY_NANOS, (long) delayCs * CENTISECOND_NANOS);
                    }
                    String method = readStringAttr(gce, "disposalMethod");
                    if (method != null) {
                        disposal = method;
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to safe defaults if optional GIF metadata blocks are absent or malformed.
        }

        return new FrameMeta(left, top, width, height, delayNanos, disposal);
    }

    private static @Nullable Node findChild(Node parent, String name) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (name.equalsIgnoreCase(child.getNodeName())) {
                return child;
            }
        }

        return null;
    }

    private static int readIntAttr(Node node, String attrName, int defaultValue) {
        String text = readStringAttr(node, attrName);
        if (text == null) {
            return defaultValue;
        }

        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException invalid) {
            return defaultValue;
        }
    }

    private static @Nullable String readStringAttr(Node node, String attrName) {
        NamedNodeMap attrs = node.getAttributes();
        if (attrs == null) {
            return null;
        }

        Node attr = attrs.getNamedItem(attrName);

        return attr != null ? attr.getNodeValue() : null;
    }

    private static ImageReader createGifReader() {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        ImageReader fallback = null;

        while (readers.hasNext()) {
            ImageReader candidate = readers.next();
            if (candidate.getClass().getName().startsWith("com.sun.imageio.")) {
                return candidate;
            }
            if (fallback == null) {
                fallback = candidate;
            }
        }

        if (fallback == null) {
            throw new SourceLoadException("gif unreadable: no GIF decoder available");
        }

        return fallback;
    }

    private static void checkNotInterrupted() {
        if (Thread.interrupted()) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("gif decoding interrupted");
        }
    }

    private record FrameMeta(int left, int top, int width, int height, long delayNanos, String disposalMethod) {}
}
