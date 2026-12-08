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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

final class MediaSettingsTest {
    @Test
    void defaultsMatchSpecAndAreWithinCeilings() {
        MediaSettings defaults = MediaSettings.defaults();

        assertThat(defaults.maxImagePixels()).isEqualTo(16_000_000);
        assertThat(defaults.maxLocalFileBytes()).isEqualTo(16L * 1024 * 1024);
        assertThat(defaults.mediaThreads()).isEqualTo(2);
        assertThat(defaults.maxCacheBytes()).isEqualTo(256L * 1024 * 1024);
        assertThat(defaults.maxGifFrames()).isEqualTo(600);
        assertThat(defaults.maxAnimationMemoryBytes()).isEqualTo(32L * 1024 * 1024);
    }

    @Test
    void refusesValuesOutsideAllowedRanges() {
        assertThatThrownBy(() -> new MediaSettings(
                        0,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.MAX_IMAGE_PIXELS_CEILING + 1,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        0L,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        MediaSettings.MAX_LOCAL_FILE_BYTES_CEILING + 1,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        0,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        MediaSettings.MEDIA_THREADS_CEILING + 1,
                        MediaSettings.DEFAULT_MAX_CACHE_BYTES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MediaSettings(
                        MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                        MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                        MediaSettings.DEFAULT_MEDIA_THREADS,
                        MediaSettings.MAX_CACHE_BYTES_CEILING + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
