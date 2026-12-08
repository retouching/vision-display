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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

final class ViewerCullerTest {
    private static final UUID WORLD = new UUID(1L, 1L);
    private static final UUID OTHER_WORLD = new UUID(2L, 2L);
    private static final UUID PLAYER = new UUID(3L, 3L);
    private static final String PLAYER_NAME = "Alice";

    @Test
    void returnsAbsentWhenPlayerIsInDifferentWorld() {
        ScreenLayout layout = southScreen();
        var snapshot = new PlayerSnapshot(PLAYER, PLAYER_NAME, OTHER_WORLD, 0.5, 64.5, 5.5);

        ViewerStatus status = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, snapshot);

        assertThat(status).isEqualTo(ViewerStatus.ABSENT);
    }

    @Test
    void returnsActiveWhenWithinUpdateDistanceAndInFront() {
        ScreenLayout layout = southScreen();
        var snapshot = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 10.5);

        ViewerStatus status = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ABSENT, snapshot);

        assertThat(status).isEqualTo(ViewerStatus.ACTIVE);
    }

    @Test
    void returnsPausedWhenBehindScreenPlane() {
        ScreenLayout layout = southScreen();
        var snapshot = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, -5.5);

        ViewerStatus status = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, snapshot);

        assertThat(status).isEqualTo(ViewerStatus.PAUSED);
    }

    @Test
    void returnsPausedWhenBetweenUpdateAndViewDistance() {
        ScreenLayout layout = southScreen();
        var snapshot = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 55.5);

        ViewerStatus status = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, snapshot);

        assertThat(status).isEqualTo(ViewerStatus.PAUSED);
    }

    @Test
    void appliesLeaveHysteresisBeforeReturningAbsent() {
        ScreenLayout layout = southScreen();
        var justBeyondView = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 68.5);
        var beyondHysteresis = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 73.5);

        ViewerStatus entering = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ABSENT, justBeyondView);
        ViewerStatus staying = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, justBeyondView);
        ViewerStatus leaving = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.PAUSED, beyondHysteresis);

        assertThat(entering).isEqualTo(ViewerStatus.ABSENT);
        assertThat(staying).isEqualTo(ViewerStatus.PAUSED);
        assertThat(leaving).isEqualTo(ViewerStatus.ABSENT);
    }

    @Test
    void appliesPlaneHysteresisToPreventFlickeringAtScreenPlaneBoundary() {
        ScreenLayout layout = southScreen();
        var slightlyBehind = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 0.2);
        var clearlyBehind = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, -0.1);
        var backInFront = new PlayerSnapshot(PLAYER, PLAYER_NAME, WORLD, 0.5, 64.5, 0.6);

        ViewerStatus stayingActive = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, slightlyBehind);
        ViewerStatus enteringPaused = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.ACTIVE, clearlyBehind);
        ViewerStatus stayingPaused = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.PAUSED, slightlyBehind);
        ViewerStatus resumingActive = ViewerCuller.evaluate(layout, 64, 48, ViewerStatus.PAUSED, backInFront);

        assertThat(ViewerCuller.PLANE_HYSTERESIS_BLOCKS).isPositive();
        assertThat(stayingActive).isEqualTo(ViewerStatus.ACTIVE);
        assertThat(enteringPaused).isEqualTo(ViewerStatus.PAUSED);
        assertThat(stayingPaused).isEqualTo(ViewerStatus.PAUSED);
        assertThat(resumingActive).isEqualTo(ViewerStatus.ACTIVE);
    }

    private static ScreenLayout southScreen() {
        var geometry = new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.SOUTH, 1, 1);

        return ScreenLayout.create(geometry, 100, 1000);
    }
}
