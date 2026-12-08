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

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Immutable rendering options controlling how images and GIFs are fitted and quantised into the map palette.
 *
 * <p>Instances are immutable and safe to share across threads. {@link Builder} instances are mutable and not
 * thread-safe.
 *
 * @since 0.1.0
 */
public final class RenderOptions {
    private static final int DEFAULT_ALPHA_THRESHOLD = 128;
    private static final int MAX_ALPHA_THRESHOLD = 255;
    private static final RenderOptions DEFAULTS =
            new RenderOptions(FitMode.FIT, DitherMode.BAYER, DEFAULT_ALPHA_THRESHOLD);

    private final FitMode fitMode;
    private final DitherMode ditherMode;
    private final int alphaThreshold;

    private RenderOptions(FitMode fitMode, DitherMode ditherMode, int alphaThreshold) {
        this.fitMode = fitMode;
        this.ditherMode = ditherMode;
        this.alphaThreshold = alphaThreshold;
    }

    /**
     * Returns the default rendering options: {@link FitMode#FIT}, {@link DitherMode#BAYER}, and an alpha threshold of
     * {@code 128}.
     *
     * @return the default rendering options
     * @since 0.1.0
     */
    public static RenderOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a new builder initialised with {@link #defaults()}.
     *
     * @return a new builder
     * @since 0.1.0
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns how the image is fitted to the screen dimensions.
     *
     * @return the fit mode
     * @since 0.1.0
     */
    public FitMode fitMode() {
        return fitMode;
    }

    /**
     * Returns the dithering algorithm used during colour quantisation.
     *
     * @return the dither mode
     * @since 0.1.0
     */
    public DitherMode ditherMode() {
        return ditherMode;
    }

    /**
     * Returns the alpha threshold in {@code [0, 255]} below which pixels become transparent.
     *
     * @return the alpha threshold
     * @since 0.1.0
     */
    public int alphaThreshold() {
        return alphaThreshold;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RenderOptions that)) {
            return false;
        }

        return alphaThreshold == that.alphaThreshold && fitMode == that.fitMode && ditherMode == that.ditherMode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(fitMode, ditherMode, alphaThreshold);
    }

    @Override
    public String toString() {
        return "RenderOptions[fitMode="
                + fitMode
                + ", ditherMode="
                + ditherMode
                + ", alphaThreshold="
                + alphaThreshold
                + "]";
    }

    /**
     * Builder for {@link RenderOptions}.
     *
     * <p>Builder instances are mutable and must be confined to a single thread.
     *
     * @since 0.1.0
     */
    public static final class Builder {
        private FitMode fitMode = FitMode.FIT;
        private DitherMode ditherMode = DitherMode.BAYER;
        private int alphaThreshold = DEFAULT_ALPHA_THRESHOLD;

        private Builder() {}

        /**
         * Sets how the image is fitted to the screen dimensions.
         *
         * @param fitMode the fit mode
         * @return this builder
         * @throws NullPointerException if {@code fitMode} is null
         * @since 0.1.0
         */
        public Builder fitMode(FitMode fitMode) {
            this.fitMode = Objects.requireNonNull(fitMode, "fitMode");
            return this;
        }

        /**
         * Sets the dithering algorithm used during colour quantisation.
         *
         * @param ditherMode the dither mode
         * @return this builder
         * @throws NullPointerException if {@code ditherMode} is null
         * @since 0.1.0
         */
        public Builder ditherMode(DitherMode ditherMode) {
            this.ditherMode = Objects.requireNonNull(ditherMode, "ditherMode");
            return this;
        }

        /**
         * Sets the alpha threshold in {@code [0, 255]} below which pixels become transparent.
         *
         * @param alphaThreshold the alpha threshold, from {@code 0} to {@code 255} inclusive
         * @return this builder
         * @throws IllegalArgumentException if {@code alphaThreshold} is outside {@code [0, 255]}
         * @since 0.1.0
         */
        public Builder alphaThreshold(int alphaThreshold) {
            if (alphaThreshold < 0 || alphaThreshold > MAX_ALPHA_THRESHOLD) {
                throw new IllegalArgumentException("alphaThreshold must be between 0 and 255, found " + alphaThreshold);
            }

            this.alphaThreshold = alphaThreshold;
            return this;
        }

        /**
         * Builds an immutable {@link RenderOptions} instance.
         *
         * @return the built options
         * @since 0.1.0
         */
        public RenderOptions build() {
            return new RenderOptions(fitMode, ditherMode, alphaThreshold);
        }
    }
}
