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

package party.maigo.visiondisplay.core.viewer;

import java.util.Objects;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

/** Stateless culling evaluator computing a viewer's target {@link ViewerStatus} from an immutable position snapshot. */
public final class ViewerCuller {
    /** Distance in blocks beyond {@code viewDistance} before an already-entered viewer leaves (P11). */
    public static final int LEAVE_HYSTERESIS_BLOCKS = 8;

    /** Distance in blocks behind the screen plane before an active viewer pauses, avoiding plane flicker (P11). */
    public static final double PLANE_HYSTERESIS_BLOCKS = 0.5;

    /** Margin in blocks beyond {@code viewDistance} within which a player uses the near sampling cadence (P11). */
    public static final int SAMPLE_MARGIN_BLOCKS = 16;

    /** Sampling period in ticks for a player near at least one screen (P11). */
    public static final long NEAR_SAMPLE_TICKS = 4L;

    /** Sampling period in ticks for a player far from every screen in its world (P11). */
    public static final long FAR_SAMPLE_TICKS = 40L;

    private ViewerCuller() {}

    /**
     * Evaluates the target {@link ViewerStatus} of a player relative to one screen.
     *
     * @param layout the screen layout
     * @param viewDistance the screen's view distance in blocks
     * @param updateDistance the screen's update distance in blocks
     * @param current the player's current status on this screen
     * @param snapshot the player's immutable position snapshot
     * @return the target status ({@link ViewerStatus#ABSENT}, {@link ViewerStatus#PAUSED} or
     *     {@link ViewerStatus#ACTIVE})
     */
    public static ViewerStatus evaluate(
            ScreenLayout layout, int viewDistance, int updateDistance, ViewerStatus current, PlayerSnapshot snapshot) {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(snapshot, "snapshot");

        if (!snapshot.worldId().equals(layout.geometry().world())) {
            return ViewerStatus.ABSENT;
        }

        double distSq = layout.distanceSquaredTo(snapshot.x(), snapshot.y(), snapshot.z());
        double effectiveView = current == ViewerStatus.ABSENT
                ? (double) viewDistance
                : (double) viewDistance + LEAVE_HYSTERESIS_BLOCKS;

        if (distSq > effectiveView * effectiveView) {
            return ViewerStatus.ABSENT;
        }

        double updateDist = updateDistance;
        double signedDistance = layout.signedDistanceToPlane(snapshot.x(), snapshot.y(), snapshot.z());
        boolean inFront =
                current == ViewerStatus.ACTIVE ? signedDistance >= -PLANE_HYSTERESIS_BLOCKS : signedDistance >= 0.0;

        if (distSq > updateDist * updateDist || !inFront) {
            return ViewerStatus.PAUSED;
        }

        return ViewerStatus.ACTIVE;
    }
}
