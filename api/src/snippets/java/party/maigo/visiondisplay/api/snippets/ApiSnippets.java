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

package party.maigo.visiondisplay.api.snippets;

import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.VisionDisplay;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlTemplate;

final class ApiSnippets {
    private ApiSnippets() {}

    static Screen firstScreen(Plugin plugin, UUID worldId) {
        // @start region="first-screen"
        ScreenService service = VisionDisplay.service();
        var geometry = new ScreenGeometry(worldId, 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        ScreenSpec spec = ScreenSpec.builder("lobby", geometry)
                .initialSource(ContentSource.image(Path.of("plugins/MyPlugin/banner.png")))
                .build();
        Screen screen = service.create(plugin, spec);
        // @end
        return screen;
    }

    static void perPlayerSource(Screen screen, UUID playerId) {
        // @start region="per-player-source"
        var avatarUrl = UrlTemplate.parse("https://cdn.example.com/avatars/{uuid}.png");
        ContentSource personal = ContentSource.url(avatarUrl, Duration.ofMinutes(5), RenderOptions.defaults());
        screen.setSource(playerId, personal);
        // @end
    }
}
