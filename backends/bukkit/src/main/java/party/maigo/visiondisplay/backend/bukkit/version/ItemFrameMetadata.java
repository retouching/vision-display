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

package party.maigo.visiondisplay.backend.bukkit.version;

/**
 * Versioned entity metadata indices for a virtual {@code glow_item_frame}.
 *
 * @param entityFlagsIndex metadata index of base {@code Entity} flags (always {@code 0})
 * @param invisibleFlag bitmask marking the entity invisible ({@code 0x20})
 * @param directionIndex metadata index of {@code HangingEntity} direction ({@code -1} before 1.21.6, {@code 8} from
 *     1.21.6 onward)
 * @param itemIndex metadata index of the displayed {@code ItemStack} ({@code 8} before 1.21.6, {@code 9} from 1.21.6)
 * @param rotationIndex metadata index of the item rotation ({@code 9} before 1.21.6, {@code 10} from 1.21.6)
 */
public record ItemFrameMetadata(
        int entityFlagsIndex, byte invisibleFlag, int directionIndex, int itemIndex, int rotationIndex) {
    /**
     * Returns whether this Minecraft version includes an explicit {@code HangingEntity} direction metadata field.
     *
     * @return {@code true} if {@link #directionIndex()} is non-negative
     */
    public boolean hasDirection() {
        return directionIndex >= 0;
    }
}
