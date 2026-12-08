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

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.VisionDisplay;
import party.maigo.visiondisplay.api.event.PlaybackEndEvent;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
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

    static void globalImageSource(Screen screen) {
        // @start region="global-image-source"
        RenderOptions options = RenderOptions.builder()
                .fitMode(FitMode.FILL)
                .ditherMode(DitherMode.BAYER)
                .alphaThreshold(128)
                .build();
        screen.setSource(ContentSource.image(Path.of("plugins/MyPlugin/map.png"), options));
        // @end
    }

    static void perPlayerSource(Screen screen, UUID playerId) {
        // @start region="per-player-source"
        var avatarUrl = UrlTemplate.parse("https://cdn.example.com/avatars/{uuid}.png");
        ContentSource personal = ContentSource.url(avatarUrl, Duration.ofMinutes(5), RenderOptions.defaults());
        screen.setSource(playerId, personal);
        // @end
    }

    static void clearPerPlayerSource(Screen screen, UUID playerId) {
        // @start region="clear-per-player-source"
        screen.clearSource(playerId);
        // @end
    }

    static void customBufferedImageSource(Screen screen) {
        // @start region="custom-buffered-image"
        ContentSource custom = ContentSource.custom(sink -> {
            var frame = new BufferedImage(sink.width(), sink.height(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = frame.createGraphics();
            graphics.setColor(Color.DARK_GRAY);
            graphics.fillRect(0, 0, frame.getWidth(), frame.getHeight());
            graphics.dispose();
            sink.submit(frame);
        });
        screen.setSource(custom);
        // @end
    }

    static void customIndexedSource(Screen screen, MapPalette palette) {
        // @start region="custom-indexed-frame"
        byte fillIndex = palette.nearest(0xFF3366CC);
        ContentSource custom = ContentSource.custom(sink -> {
            byte[] pixels = new byte[sink.width() * sink.height()];
            Arrays.fill(pixels, fillIndex);
            sink.submitIndexed(pixels);
        });
        screen.setSource(custom);
        // @end
    }

    static void videoPlayback(Screen screen) {
        // @start region="video-playback"
        screen.setSource(ContentSource.video(Path.of("plugins/MyPlugin/intro.vf")));
        Playback playback = screen.playback();
        playback.setLooping(false);
        playback.play();
        // @end
    }

    static void playbackControls(Screen screen) {
        // @start region="playback-controls"
        Playback playback = screen.playback();
        if (playback.state() == PlaybackState.PLAYING) {
            playback.pause();
            playback.seek(Duration.ofSeconds(10));
        }
        // @end
    }

    static final class PlaybackEndListener implements Listener {
        private final ScreenService service;

        PlaybackEndListener(ScreenService service) {
            this.service = service;
        }

        // @start region="playback-end-listener"
        @EventHandler
        void onPlaybackEnd(PlaybackEndEvent event) {
            service.screen(event.screenId()).ifPresent(screen -> {
                screen.playback().seek(Duration.ZERO);
                screen.playback().play();
            });
        }
        // @end
    }
}
