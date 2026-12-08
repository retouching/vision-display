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
import java.util.UUID;
import party.maigo.visiondisplay.core.schedule.PlayerView;

/**
 * Immutable position snapshot of a player used by the engine for culling and per-viewer URL template expansion (P2).
 *
 * @param playerId the player unique id
 * @param playerName the player username sampled on the owning server thread
 * @param worldId the unique id of the world the player is in
 * @param x the player X coordinate
 * @param y the player Y coordinate
 * @param z the player Z coordinate
 */
public record PlayerSnapshot(UUID playerId, String playerName, UUID worldId, double x, double y, double z) {
    /** Validates non-null identifiers. */
    public PlayerSnapshot {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(playerName, "playerName");
        Objects.requireNonNull(worldId, "worldId");
    }

    /**
     * Copies a sampled {@link PlayerView} into a {@link PlayerSnapshot}.
     *
     * @param view the sampled player view
     * @return the immutable snapshot
     */
    public static PlayerSnapshot of(PlayerView view) {
        Objects.requireNonNull(view, "view");
        return new PlayerSnapshot(view.playerId(), view.playerName(), view.worldId(), view.x(), view.y(), view.z());
    }
}
