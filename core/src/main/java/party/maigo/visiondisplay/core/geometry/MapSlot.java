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

package party.maigo.visiondisplay.core.geometry;

import java.util.Objects;

/**
 * Placement and protocol identifiers of one map slot within a screen.
 *
 * @param index the linear map index ({@code row * columns + column})
 * @param column the zero-based map column from left to right
 * @param row the zero-based map row from top to bottom
 * @param position the block coordinates of the item frame
 * @param entityId the virtual entity id of the item frame
 * @param mapId the virtual map id displayed in the item frame
 */
public record MapSlot(int index, int column, int row, BlockPosition position, int entityId, int mapId) {
    /**
     * Validates the map slot fields.
     *
     * @param index the linear map index
     * @param column the zero-based map column
     * @param row the zero-based map row
     * @param position the block coordinates of the item frame
     * @param entityId the virtual entity id
     * @param mapId the virtual map id
     */
    public MapSlot {
        Objects.requireNonNull(position, "position");

        if (index < 0 || column < 0 || row < 0) {
            throw new IllegalArgumentException(
                    "slot indices must be non-negative: index=" + index + ", col=" + column + ", row=" + row);
        }
    }
}
