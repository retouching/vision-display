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

package party.maigo.visiondisplay.media.decode;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Iterator;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;

/**
 * Decodes PNG, JPEG, GIF and WebP byte arrays safely in memory without touching the disk or {@code IIORegistry}
 * (S5, S6, P10, P18).
 *
 * <p>Thread-safe: holds only immutable configuration, a stateless WebP SPI and an optional permit semaphore.
 */
public final class ImageDecoder {
    /** Multiplier bounding concurrent pixels being decoded at once (P18). */
    public static final int DECODE_PERMIT_FACTOR = 2;

    private static final Duration DEFAULT_PERMIT_TIMEOUT = Duration.ofSeconds(10);
    private static final WebPImageReaderSpi WEBP_SPI = new WebPImageReaderSpi();

    private final int maxImagePixels;
    private final @Nullable Semaphore decodePermits;
    private final Duration permitTimeout;

    /**
     * Creates a decoder enforcing {@code maxImagePixels} without a shared concurrent-pixel semaphore.
     *
     * @param maxImagePixels maximum allowed {@code width * height} per image
     */
    public ImageDecoder(int maxImagePixels) {
        this(maxImagePixels, null, DEFAULT_PERMIT_TIMEOUT);
    }

    /**
     * Creates a decoder enforcing {@code maxImagePixels} and acquiring pixel permits from {@code decodePermits}
     * before allocating pixel buffers (P18).
     *
     * @param maxImagePixels maximum allowed {@code width * height} per image
     * @param decodePermits optional shared semaphore of concurrent pixel permits
     */
    public ImageDecoder(int maxImagePixels, @Nullable Semaphore decodePermits) {
        this(maxImagePixels, decodePermits, DEFAULT_PERMIT_TIMEOUT);
    }

    ImageDecoder(int maxImagePixels, @Nullable Semaphore decodePermits, Duration permitTimeout) {
        if (maxImagePixels < 1) {
            throw new IllegalArgumentException("maxImagePixels must be positive: " + maxImagePixels);
        }

        this.maxImagePixels = maxImagePixels;
        this.decodePermits = decodePermits;
        this.permitTimeout = Objects.requireNonNull(permitTimeout, "permitTimeout");
    }

    /**
     * Decodes raw image bytes at their native resolution after validating magic bytes and header dimensions.
     *
     * @param bytes raw encoded image bytes
     * @return the decoded ARGB image
     * @throws SourceRefusedException if the format is unsupported or dimensions exceed {@code maxImagePixels}
     * @throws SourceLoadException if decoding fails or is interrupted
     */
    public DecodedImage decode(byte[] bytes) {
        return decode(bytes, 0, 0);
    }

    /**
     * Decodes raw image bytes, applying source subsampling when the image is at least twice the target size on both
     * axes.
     *
     * @param bytes raw encoded image bytes
     * @param targetWidth target display width in pixels, or {@code <= 0} to disable subsampling
     * @param targetHeight target display height in pixels, or {@code <= 0} to disable subsampling
     * @return the decoded ARGB image
     * @throws SourceRefusedException if the format is unsupported or dimensions exceed {@code maxImagePixels}
     * @throws SourceLoadException if decoding fails or is interrupted
     */
    public DecodedImage decode(byte[] bytes, int targetWidth, int targetHeight) {
        Objects.requireNonNull(bytes, "bytes");

        ImageFormat format = ImageFormat.detect(bytes);
        ImageReader reader = createReader(format);
        int acquiredPermits = 0;

        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);

            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            int pixelCount = validateDimensions(width, height);
            acquiredPermits = acquirePermits(pixelCount);

            ImageReadParam param = buildReadParam(reader, width, height, targetWidth, targetHeight);
            BufferedImage image = reader.read(0, param);

            return extractPixels(image);
        } catch (VisionDisplayException refusal) {
            throw refusal;
        } catch (IOException | RuntimeException broken) {
            throw new SourceLoadException("image unreadable: decoding failed", broken);
        } finally {
            reader.dispose();
            releasePermits(acquiredPermits);
        }
    }

    private ImageReader createReader(ImageFormat format) {
        if (format == ImageFormat.WEBP) {
            try {
                return WEBP_SPI.createReaderInstance();
            } catch (IOException failure) {
                throw new SourceLoadException("image unreadable: WebP decoder unavailable", failure);
            }
        }

        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.formatName());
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
            throw new SourceLoadException("image unreadable: no decoder for " + format.formatName());
        }

        return fallback;
    }

    private int validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new SourceRefusedException("image refused: invalid dimensions " + width + "x" + height);
        }

        long pixels = Math.multiplyExact((long) width, (long) height);
        if (pixels > maxImagePixels) {
            throw new SourceRefusedException(
                    "image refused: " + width + "x" + height + " exceeds limit of " + maxImagePixels + " pixels");
        }

        return Math.toIntExact(pixels);
    }

    private int acquirePermits(int pixelCount) {
        if (decodePermits == null) {
            return 0;
        }

        try {
            if (!decodePermits.tryAcquire(pixelCount, permitTimeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new SourceLoadException("image load timed out: decode memory budget busy");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SourceLoadException("image load interrupted while waiting for decode budget", interrupted);
        }

        return pixelCount;
    }

    private void releasePermits(int permits) {
        if (decodePermits != null && permits > 0) {
            decodePermits.release(permits);
        }
    }

    private static ImageReadParam buildReadParam(
            ImageReader reader, int width, int height, int targetWidth, int targetHeight) {
        ImageReadParam param = reader.getDefaultReadParam();

        if (targetWidth > 0 && targetHeight > 0) {
            int subX = width / targetWidth;
            int subY = height / targetHeight;
            int sub = Math.min(subX, subY);

            if (sub >= 2) {
                param.setSourceSubsampling(sub, sub, 0, 0);
            }
        }

        return param;
    }

    private DecodedImage extractPixels(@Nullable BufferedImage image) {
        if (image == null) {
            throw new SourceLoadException("image unreadable: decoder returned no image");
        }

        int width = image.getWidth();
        int height = image.getHeight();
        int totalPixels = validateDimensions(width, height);
        int[] argb = new int[totalPixels];

        for (int y = 0; y < height; y++) {
            if (Thread.interrupted()) {
                Thread.currentThread().interrupt();
                throw new SourceLoadException("image decoding interrupted");
            }

            image.getRGB(0, y, width, 1, argb, y * width, width);
        }

        return new DecodedImage(width, height, argb);
    }
}
