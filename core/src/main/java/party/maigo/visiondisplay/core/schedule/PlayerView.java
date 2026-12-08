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

package party.maigo.visiondisplay.core.schedule;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable position snapshot of a player sampled on the server thread that owns that player (P2).
 *
 * @param playerId the player unique id
 * @param playerName the player username sampled on the owning server thread
 * @param worldId the unique id of the world the player is in
 * @param x the player X coordinate
 * @param y the player Y coordinate
 * @param z the player Z coordinate
 */
public record PlayerView(UUID playerId, String playerName, UUID worldId, double x, double y, double z) {
    /** Validates non-null identifiers. */
    public PlayerView {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(playerName, "playerName");
        Objects.requireNonNull(worldId, "worldId");
    }
}
