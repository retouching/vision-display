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

package party.maigo.visiondisplay.plugin;

import java.nio.file.Path;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

/** The Bukkit plugin class of Vision Display. */
public final class VisionDisplayPlugin extends JavaPlugin {
    private @Nullable StartedPlugin started;

    /** Creates the plugin instance; invoked by the Bukkit plugin loader. */
    public VisionDisplayPlugin() {}

    @Override
    public void onEnable() {
        Path dataFolder = getDataFolder().toPath();

        try {
            started = StartedPlugin.start(this, dataFolder);
        } catch (RuntimeException failure) {
            getLogger().log(Level.SEVERE, "Vision Display could not start", failure);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        StartedPlugin current = started;
        started = null;

        if (current != null) {
            current.stop();
        }
    }
}
