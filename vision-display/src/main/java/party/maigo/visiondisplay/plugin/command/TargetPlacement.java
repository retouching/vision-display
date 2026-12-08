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

package party.maigo.visiondisplay.plugin.command;

import java.util.Objects;
import java.util.UUID;
import party.maigo.visiondisplay.api.ScreenFacing;

/** Target block placement resolved from the face a player is looking at. */
record TargetPlacement(UUID worldId, String worldName, int originX, int originY, int originZ, ScreenFacing facing) {
    TargetPlacement {
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(facing, "facing");
    }
}
