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

import java.util.Objects;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

/**
 * Target screen layout and map palette passed to a {@link SourceResolver}.
 *
 * @param layout the immutable screen layout
 * @param palette the map palette of the running server
 */
public record SourceContext(ScreenLayout layout, MapPalette palette) {
    /** Validates non-null components. */
    public SourceContext {
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(palette, "palette");
    }
}
