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

package party.maigo.visiondisplay.media;

/**
 * Immutable settings and hard ceilings consumed by the {@code media} module (L15, S15).
 *
 * @param maxImagePixels maximum pixel count ({@code width * height}) allowed in a source image ({@code 1..67_108_864})
 * @param maxLocalFileBytes maximum byte length of a local image or GIF file ({@code 1..67_108_864})
 * @param mediaThreads number of platform threads in the media pool ({@code 1..8})
 * @param maxCacheBytes maximum total byte budget of the decoded still-image cache ({@code 1..1_073_741_824})
 */
public record MediaSettings(int maxImagePixels, long maxLocalFileBytes, int mediaThreads, long maxCacheBytes) {
    /** Default maximum pixels in a source image (16 MP). */
    public static final int DEFAULT_MAX_IMAGE_PIXELS = 16_000_000;

    /** Hard ceiling for {@code limits.max-image-pixels} (64 MP). */
    public static final int MAX_IMAGE_PIXELS_CEILING = 67_108_864;

    /** Default maximum local image or GIF file size (16 MiB). */
    public static final long DEFAULT_MAX_LOCAL_FILE_BYTES = 16L * 1024 * 1024;

    /** Hard ceiling for {@code limits.max-local-file-bytes} (64 MiB). */
    public static final long MAX_LOCAL_FILE_BYTES_CEILING = 64L * 1024 * 1024;

    /** Default number of media pool threads. */
    public static final int DEFAULT_MEDIA_THREADS = 2;

    /** Hard ceiling for {@code engine.media-threads}. */
    public static final int MEDIA_THREADS_CEILING = 8;

    /** Default byte budget of the decoded frame cache (256 MiB). */
    public static final long DEFAULT_MAX_CACHE_BYTES = 256L * 1024 * 1024;

    /** Hard ceiling for {@code limits.max-total-memory} (1024 MiB). */
    public static final long MAX_CACHE_BYTES_CEILING = 1024L * 1024 * 1024;

    /** Validates every limit against its positive lower bound and hard ceiling (S15). */
    public MediaSettings {
        requireRange("maxImagePixels", maxImagePixels, 1, MAX_IMAGE_PIXELS_CEILING);
        requireRange("maxLocalFileBytes", maxLocalFileBytes, 1L, MAX_LOCAL_FILE_BYTES_CEILING);
        requireRange("mediaThreads", mediaThreads, 1, MEDIA_THREADS_CEILING);
        requireRange("maxCacheBytes", maxCacheBytes, 1L, MAX_CACHE_BYTES_CEILING);
    }

    /**
     * Returns the default media settings.
     *
     * @return the default settings
     */
    public static MediaSettings defaults() {
        return new MediaSettings(
                DEFAULT_MAX_IMAGE_PIXELS, DEFAULT_MAX_LOCAL_FILE_BYTES, DEFAULT_MEDIA_THREADS, DEFAULT_MAX_CACHE_BYTES);
    }

    private static void requireRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "], found " + value);
        }
    }
}
