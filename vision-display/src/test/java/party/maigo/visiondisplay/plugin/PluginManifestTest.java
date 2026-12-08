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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

final class PluginManifestTest {
    @Test
    void declaresPluginMetadataCommandsPermissionsAndNoLibraries() throws IOException {
        YamlConfiguration manifest = loadPluginYml();

        assertThat(manifest.getString("name")).isEqualTo("VisionDisplay");
        assertThat(manifest.getString("main")).isEqualTo("party.maigo.visiondisplay.plugin.VisionDisplayPlugin");
        assertThat(manifest.getString("api-version")).isEqualTo("1.21");
        assertThat(manifest.getBoolean("folia-supported")).isTrue();
        assertThat(manifest.getStringList("depend")).containsExactly("packetevents");
        assertThat(manifest.contains("libraries")).isFalse();

        ConfigurationSection command = Objects.requireNonNull(
                manifest.getConfigurationSection("commands.visiondisplay"), "commands.visiondisplay");
        assertThat(command.getStringList("aliases")).containsExactly("vd");

        ConfigurationSection admin = Objects.requireNonNull(
                manifest.getConfigurationSection("permissions.visiondisplay.admin"), "permissions.visiondisplay.admin");
        assertThat(admin.getString("default")).isEqualTo("op");

        for (String sub : new String[] {
            "create", "remove", "list", "info", "source", "player", "refresh", "play", "pause", "seek", "profile",
            "reload"
        }) {
            String key = "visiondisplay.command." + sub;
            assertThat(manifest.getString("permissions." + key + ".default")).isEqualTo("op");
            assertThat(admin.getBoolean("children." + key)).isTrue();
        }
    }

    private static YamlConfiguration loadPluginYml() throws IOException {
        try (InputStream stream = PluginManifestTest.class.getResourceAsStream("/plugin.yml")) {
            assertThat(stream).as("plugin.yml on classpath").isNotNull();
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return YamlConfiguration.loadConfiguration(reader);
            }
        }
    }
}
