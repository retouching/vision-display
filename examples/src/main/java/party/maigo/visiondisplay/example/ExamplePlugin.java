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

package party.maigo.visiondisplay.example;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.VisionDisplay;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.FrameSink;

/**
 * Example third-party plugin that creates a screen and pushes animated indexed frames through the public API.
 *
 * <p>The {@code screen} field is written and read solely on the server thread in {@link #onEnable()} and
 * {@link #onDisable()}.
 */
public final class ExamplePlugin extends JavaPlugin {
    private static final String SCREEN_ID = "example-wave";
    private static final long FRAME_INTERVAL_NANOS = 100_000_000L;

    private final AtomicBoolean running = new AtomicBoolean();
    private @Nullable Screen screen;

    @Override
    public void onEnable() {
        List<World> worlds = getServer().getWorlds();
        if (worlds.isEmpty()) {
            getLogger().warning("No world loaded; skipping Vision Display example screen creation.");
            return;
        }

        running.set(true);
        ScreenService service = VisionDisplay.service();
        MapPalette palette = service.palette();
        byte[] stripeColors = {
            palette.nearest(0xFF1F4E79),
            palette.nearest(0xFF2E75B6),
            palette.nearest(0xFF5B9BD5),
            palette.nearest(0xFF9DC3E6)
        };

        var geometry = new ScreenGeometry(worlds.getFirst().getUID(), 0, 70, 0, ScreenFacing.NORTH, 2, 2);
        ScreenSpec spec = ScreenSpec.builder(SCREEN_ID, geometry)
                .initialSource(ContentSource.custom(sink -> pushAnimatedStripes(sink, stripeColors, running)))
                .build();

        screen = service.create(this, spec);
        getLogger().info("Created Vision Display example screen " + screen.id());
    }

    @Override
    public void onDisable() {
        running.set(false);
        Screen active = screen;
        screen = null;

        if (active != null) {
            active.remove();
        }
    }

    private static void pushAnimatedStripes(FrameSink sink, byte[] colors, AtomicBoolean running) {
        int width = sink.width();
        int height = sink.height();
        byte[] frame = new byte[width * height];
        int step = 0;

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            for (int y = 0; y < height; y++) {
                int rowOffset = y * width;

                for (int x = 0; x < width; x++) {
                    int band = ((x + y + step * 4) / 32) & 3;
                    frame[rowOffset + x] = colors[band];
                }
            }

            sink.submitIndexed(frame);
            step++;
            LockSupport.parkNanos(FRAME_INTERVAL_NANOS);
        }
    }
}
