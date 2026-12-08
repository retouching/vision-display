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

/** Lifecycle state of a viewer on one screen. */
public enum ViewerStatus {
    /** The client has no item frames and receives nothing. */
    ABSENT,

    /** The client has item frames and receives dirty map updates on each frame. */
    ACTIVE,

    /** The client keeps its item frames while map updates are paused and dirty tiles accumulate. */
    PAUSED
}
