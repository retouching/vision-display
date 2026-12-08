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
import java.util.Objects;

/**
 * Local still image or animated GIF source.
 *
 * <p>Instances are immutable and safe to share across threads.
 *
 * @param file the path to the local image or GIF file
 * @param options how the image is fitted and dithered
 * @since 0.1.0
 */
public record ImageSource(Path file, RenderOptions options) implements ContentSource {
    /**
     * Creates an image source.
     *
     * @param file the path to the local image or GIF file
     * @param options how the image is fitted and dithered
     * @throws NullPointerException if {@code file} or {@code options} is null
     * @since 0.1.0
     */
    public ImageSource {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(options, "options");
    }
}
