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

/**
 * Entry point and core screen types of the Vision Display public Java API.
 *
 * <p>Third-party plugins obtain the active {@link party.maigo.visiondisplay.api.ScreenService} through
 * {@link party.maigo.visiondisplay.api.VisionDisplay#service()} and create packet-only map screens without holding
 * server or player references.
 *
 * @since 0.1.0
 */
@NullMarked
package party.maigo.visiondisplay.api;

import org.jspecify.annotations.NullMarked;
