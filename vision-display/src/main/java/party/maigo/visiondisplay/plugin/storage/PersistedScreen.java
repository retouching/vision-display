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

package party.maigo.visiondisplay.plugin.storage;

import java.util.Objects;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.ScreenFacing;

/**
 * Immutable persisted screen record stored in {@code screens.yml}.
 *
 * @param id screen identifier with original casing
 * @param worldName name of the world containing the screen
 * @param originX X block coordinate of the top-left map
 * @param originY Y block coordinate of the top-left map
 * @param originZ Z block coordinate of the top-left map
 * @param facing direction the screen faces
 * @param columns width in maps
 * @param rows height in maps
 * @param glowing whether item frames glow
 * @param source optional persisted global source
 */
public record PersistedScreen(
        String id,
        String worldName,
        int originX,
        int originY,
        int originZ,
        ScreenFacing facing,
        int columns,
        int rows,
        boolean glowing,
        @Nullable PersistedSource source) {
    /** Validates non-null fields and positive dimensions. */
    public PersistedScreen {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(facing, "facing");

        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("screen size must be at least 1x1, found " + columns + "x" + rows);
        }
    }
}
