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

package party.maigo.visiondisplay.core.provider;

/**
 * A frame provider that pushes complete indexed frames asynchronously to its content group (still images, URLs, custom
 * sources).
 */
public non-sealed interface PushedFrameProvider extends FrameProvider {
    /**
     * Starts producing frames and delivers them through {@code receiver}.
     *
     * @param receiver the non-blocking callback of the owning content group
     */
    void start(FrameReceiver receiver);

    /** Notifies the provider that the group has at least one viewer and periodic refreshes may resume (P11). */
    default void onActiveViewers() {}

    /** Notifies the provider that the group has no viewers and periodic refreshes should stop (P11). */
    default void onNoViewers() {}

    /** Triggers an immediate refresh if supported by this provider. */
    default void refresh() {}
}
