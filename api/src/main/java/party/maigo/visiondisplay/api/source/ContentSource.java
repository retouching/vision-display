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

package party.maigo.visiondisplay.api.source;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Immutable description of what a screen displays.
 *
 * <p>This sealed interface may gain permitted subtypes in a minor version: a {@code switch} over it needs a
 * {@code default} branch. Third-party plugins add custom content through {@link #custom(FrameProducer)}. All
 * implementations are immutable and safe to share across threads.
 *
 * @since 0.1.0
 */
public sealed interface ContentSource permits ImageSource, UrlSource, VideoSource, CustomSource {
    /**
     * Returns a source that loads a local still image or animated GIF using {@link RenderOptions#defaults()}.
     *
     * @param file the path to the image or GIF file
     * @return the image source
     * @throws NullPointerException if {@code file} is null
     * @since 0.1.0
     */
    static ImageSource image(Path file) {
        return new ImageSource(file, RenderOptions.defaults());
    }

    /**
     * Returns a source that loads a local still image or animated GIF with explicit rendering options.
     *
     * @param file the path to the image or GIF file
     * @param options how the image is fitted and dithered
     * @return the image source
     * @throws NullPointerException if {@code file} or {@code options} is null
     * @since 0.1.0
     */
    static ImageSource image(Path file, RenderOptions options) {
        return new ImageSource(file, options);
    }

    /**
     * Returns a source that fetches a remote image or animated GIF once without periodic refresh.
     *
     * @param template the validated URL template
     * @param options how the image is fitted and dithered
     * @return the URL source
     * @throws NullPointerException if {@code template} or {@code options} is null
     * @since 0.1.0
     */
    static UrlSource url(UrlTemplate template, RenderOptions options) {
        return new UrlSource(template, Duration.ZERO, options);
    }

    /**
     * Returns a source that fetches a remote image or animated GIF and optionally refreshes it periodically.
     *
     * @param template the validated URL template
     * @param refresh the refresh interval, or {@link Duration#ZERO} for no periodic refresh
     * @param options how the image is fitted and dithered
     * @return the URL source
     * @throws NullPointerException if {@code template}, {@code refresh} or {@code options} is null
     * @throws IllegalArgumentException if {@code refresh} is negative
     * @since 0.1.0
     */
    static UrlSource url(UrlTemplate template, Duration refresh, RenderOptions options) {
        return new UrlSource(template, refresh, options);
    }

    /**
     * Returns a source that plays a pre-encoded {@code .vf} video file.
     *
     * @param vfFile the path to the {@code .vf} file
     * @return the video source
     * @throws NullPointerException if {@code vfFile} is null
     * @since 0.1.0
     */
    static VideoSource video(Path vfFile) {
        return new VideoSource(vfFile);
    }

    /**
     * Returns a source whose frames are pushed programmatically by a {@link FrameProducer}.
     *
     * @param producer the frame producer
     * @return the custom source
     * @throws NullPointerException if {@code producer} is null
     * @since 0.1.0
     */
    static CustomSource custom(FrameProducer producer) {
        return new CustomSource(producer);
    }
}
