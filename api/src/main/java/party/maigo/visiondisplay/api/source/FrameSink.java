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

import java.awt.image.BufferedImage;
import org.jetbrains.annotations.ApiStatus;

/**
 * Receiver for frames pushed by a {@link FrameProducer}.
 *
 * <p>A sink keeps only the latest submitted frame: submitting a new frame while a previous frame has not yet been
 * broadcast replaces the waiting frame without queuing. Arrays passed to {@link #submitIndexed(byte[])} are copied
 * before the method returns. Submissions to a sink whose screen has been removed are ignored. All methods are
 * thread-safe and may be called from any thread.
 *
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface FrameSink {
    /**
     * Submits a colour image to be scaled and quantised into the map palette.
     *
     * @param image the image to display
     * @throws NullPointerException if {@code image} is null
     * @since 0.1.0
     */
    void submit(BufferedImage image);

    /**
     * Submits a frame already quantised into palette indices, row by row.
     *
     * <p>The array length must equal {@code width() * height()} and every unsigned byte value must be a valid index in
     * the active {@link party.maigo.visiondisplay.api.palette.MapPalette}. The array is copied before this method
     * returns.
     *
     * @param indices the palette indices, row by row
     * @throws NullPointerException if {@code indices} is null
     * @throws IllegalArgumentException if {@code indices.length != width() * height()} or any byte is outside the
     *     palette
     * @since 0.1.0
     */
    void submitIndexed(byte[] indices);

    /**
     * Returns the width of the target screen, in pixels.
     *
     * @return the screen width in pixels
     * @since 0.1.0
     */
    int width();

    /**
     * Returns the height of the target screen, in pixels.
     *
     * @return the screen height in pixels
     * @since 0.1.0
     */
    int height();
}
