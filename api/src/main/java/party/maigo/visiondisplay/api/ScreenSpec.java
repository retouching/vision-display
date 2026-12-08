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

package party.maigo.visiondisplay.api;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Immutable specification used to create a {@link Screen}.
 *
 * <p>Screen identifiers must contain between 1 and 32 ASCII characters from {@code [A-Za-z0-9_-]}. Identifiers are
 * matched case-insensitively using {@link java.util.Locale#ROOT} and displayed with the original casing. Instances are
 * immutable and safe to share across threads. {@link Builder} instances are mutable and not thread-safe.
 *
 * @since 0.1.0
 */
public final class ScreenSpec {
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final int DEFAULT_VIEW_DISTANCE = 64;
    private static final int DEFAULT_UPDATE_DISTANCE = 48;

    private final String id;
    private final ScreenGeometry geometry;
    private final int viewDistance;
    private final int updateDistance;
    private final @Nullable ContentSource initialSource;

    private ScreenSpec(
            String id,
            ScreenGeometry geometry,
            int viewDistance,
            int updateDistance,
            @Nullable ContentSource initialSource) {
        this.id = id;
        this.geometry = geometry;
        this.viewDistance = viewDistance;
        this.updateDistance = updateDistance;
        this.initialSource = initialSource;
    }

    /**
     * Returns whether a string is a valid screen identifier (1 to 32 characters in {@code [A-Za-z0-9_-]}).
     *
     * @param id the candidate screen identifier
     * @return {@code true} if {@code id} is valid
     * @throws NullPointerException if {@code id} is null
     * @since 0.1.0
     */
    public static boolean isValidId(String id) {
        Objects.requireNonNull(id, "id");
        return ID_PATTERN.matcher(id).matches();
    }

    /**
     * Returns a new builder for a screen specification.
     *
     * @param id the screen identifier (1 to 32 characters in {@code [A-Za-z0-9_-]})
     * @param geometry the physical placement and dimensions of the screen
     * @return a new builder
     * @throws NullPointerException if {@code id} or {@code geometry} is null
     * @throws IllegalArgumentException if {@code id} does not match {@code [A-Za-z0-9_-]{1,32}}
     * @since 0.1.0
     */
    public static Builder builder(String id, ScreenGeometry geometry) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(geometry, "geometry");

        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("invalid screen id: must be 1 to 32 characters in [A-Za-z0-9_-]");
        }

        return new Builder(id, geometry);
    }

    /**
     * Returns the screen identifier with the casing provided at creation time.
     *
     * @return the screen identifier
     * @since 0.1.0
     */
    public String id() {
        return id;
    }

    /**
     * Returns the physical placement and dimensions of the screen.
     *
     * @return the screen geometry
     * @since 0.1.0
     */
    public ScreenGeometry geometry() {
        return geometry;
    }

    /**
     * Returns the distance in blocks beyond which fake item frames are destroyed for a viewer.
     *
     * @return the view distance, in blocks
     * @since 0.1.0
     */
    public int viewDistance() {
        return viewDistance;
    }

    /**
     * Returns the distance in blocks beyond which map updates pause for a viewer while item frames remain spawned.
     *
     * @return the update distance, in blocks
     * @since 0.1.0
     */
    public int updateDistance() {
        return updateDistance;
    }

    /**
     * Returns the optional initial global content source assigned when the screen is created.
     *
     * @return the initial global source, or empty if none
     * @since 0.1.0
     */
    public Optional<ContentSource> initialSource() {
        return Optional.ofNullable(initialSource);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ScreenSpec that)) {
            return false;
        }

        return viewDistance == that.viewDistance
                && updateDistance == that.updateDistance
                && id.equals(that.id)
                && geometry.equals(that.geometry)
                && Objects.equals(initialSource, that.initialSource);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, geometry, viewDistance, updateDistance, initialSource);
    }

    @Override
    public String toString() {
        return "ScreenSpec[id="
                + id
                + ", geometry="
                + geometry
                + ", viewDistance="
                + viewDistance
                + ", updateDistance="
                + updateDistance
                + ", initialSource="
                + initialSource
                + "]";
    }

    /**
     * Builder for {@link ScreenSpec}.
     *
     * <p>Builder instances are mutable and must be confined to a single thread.
     *
     * @since 0.1.0
     */
    public static final class Builder {
        private final String id;
        private final ScreenGeometry geometry;
        private int viewDistance = DEFAULT_VIEW_DISTANCE;
        private int updateDistance = DEFAULT_UPDATE_DISTANCE;
        private boolean updateDistanceSet;
        private @Nullable ContentSource initialSource;

        private Builder(String id, ScreenGeometry geometry) {
            this.id = id;
            this.geometry = geometry;
        }

        /**
         * Sets the view distance in blocks beyond which fake item frames are destroyed.
         *
         * @param viewDistance the view distance in blocks (at least {@code 1})
         * @return this builder
         * @throws IllegalArgumentException if {@code viewDistance} is less than {@code 1}
         * @since 0.1.0
         */
        public Builder viewDistance(int viewDistance) {
            if (viewDistance < 1) {
                throw new IllegalArgumentException("viewDistance must be at least 1, found " + viewDistance);
            }

            this.viewDistance = viewDistance;
            return this;
        }

        /**
         * Sets the update distance in blocks beyond which map updates pause for a viewer.
         *
         * @param updateDistance the update distance in blocks (at least {@code 1}, and at most {@code viewDistance})
         * @return this builder
         * @throws IllegalArgumentException if {@code updateDistance} is less than {@code 1}
         * @since 0.1.0
         */
        public Builder updateDistance(int updateDistance) {
            if (updateDistance < 1) {
                throw new IllegalArgumentException("updateDistance must be at least 1, found " + updateDistance);
            }

            this.updateDistance = updateDistance;
            this.updateDistanceSet = true;
            return this;
        }

        /**
         * Sets the initial global content source assigned when the screen is created.
         *
         * @param initialSource the initial global source
         * @return this builder
         * @throws NullPointerException if {@code initialSource} is null
         * @since 0.1.0
         */
        public Builder initialSource(ContentSource initialSource) {
            this.initialSource = Objects.requireNonNull(initialSource, "initialSource");
            return this;
        }

        /**
         * Builds an immutable {@link ScreenSpec}.
         *
         * @return the built screen specification
         * @throws IllegalArgumentException if an explicit {@code updateDistance} exceeds {@code viewDistance}
         * @since 0.1.0
         */
        public ScreenSpec build() {
            int effectiveUpdateDistance =
                    updateDistanceSet ? updateDistance : Math.min(DEFAULT_UPDATE_DISTANCE, viewDistance);

            if (effectiveUpdateDistance > viewDistance) {
                throw new IllegalArgumentException(
                        "updateDistance (" + effectiveUpdateDistance + ") exceeds viewDistance (" + viewDistance + ")");
            }

            return new ScreenSpec(id, geometry, viewDistance, effectiveUpdateDistance, initialSource);
        }
    }
}
