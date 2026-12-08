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

package party.maigo.visiondisplay.plugin.message;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Loads and validates {@code messages.yml} into an immutable {@link Messages} snapshot. */
public final class MessagesLoader {
    private static final String FILE_NAME = "messages.yml";
    private static final Map<String, String> DEFAULT_RAW_TEMPLATES = loadClasspathDefaults();

    private MessagesLoader() {}

    /**
     * Result of loading {@code messages.yml}.
     *
     * @param messages the resolved messages snapshot (defaults applied for missing keys)
     * @param errors validation or YAML syntax errors
     * @param warnings non-fatal warnings such as unknown keys
     */
    public record LoadResult(Messages messages, List<String> errors, List<String> warnings) {
        /** Copies lists defensively. */
        public LoadResult {
            Objects.requireNonNull(messages, "messages");
            errors = List.copyOf(errors);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * Returns the built-in default messages snapshot.
     *
     * @return default messages
     */
    public static Messages defaults() {
        return new Messages(translateAll(DEFAULT_RAW_TEMPLATES));
    }

    /**
     * Loads and validates {@code messages.yml} from {@code dataFolder}.
     *
     * @param dataFolder the plugin data folder
     * @return the load result containing translated messages, errors and warnings
     */
    public static LoadResult load(Path dataFolder) {
        Objects.requireNonNull(dataFolder, "dataFolder");

        Path file = dataFolder.resolve(FILE_NAME);
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (!Files.isRegularFile(file)) {
            errors.add(FILE_NAME + ": file not found");
            return new LoadResult(defaults(), errors, warnings);
        }

        YamlConfiguration yaml = new YamlConfiguration();

        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException failure) {
            errors.add(FILE_NAME + ": could not parse YAML");
            return new LoadResult(defaults(), errors, warnings);
        }

        Map<String, String> raw = new LinkedHashMap<>(DEFAULT_RAW_TEMPLATES);

        for (String key : yaml.getKeys(false)) {
            if (!DEFAULT_RAW_TEMPLATES.containsKey(key)) {
                warnings.add(FILE_NAME + ": unknown key \"" + LogSanitizer.sanitizeForLog(key) + "\"");
                continue;
            }

            Object value = yaml.get(key);
            if (!(value instanceof String text)) {
                errors.add(FILE_NAME
                        + ": "
                        + key
                        + " must be a string, found \""
                        + LogSanitizer.sanitizeForLog(String.valueOf(value))
                        + "\"");
                continue;
            }

            raw.put(key, text);
        }

        return new LoadResult(new Messages(translateAll(raw)), errors, warnings);
    }

    /**
     * Loads {@code messages.yml} for plugin startup, logging any warnings or errors and falling back to defaults for
     * invalid entries.
     *
     * @param dataFolder the plugin data folder
     * @param logger the plugin logger
     * @return the resolved messages snapshot
     */
    public static Messages loadForStartup(Path dataFolder, System.Logger logger) {
        Objects.requireNonNull(dataFolder, "dataFolder");
        Objects.requireNonNull(logger, "logger");

        LoadResult result = load(dataFolder);

        for (String warning : result.warnings()) {
            logger.log(System.Logger.Level.WARNING, "{0}", warning);
        }
        for (String error : result.errors()) {
            logger.log(System.Logger.Level.WARNING, "{0}", error);
        }

        return result.messages();
    }

    private static Map<String, String> translateAll(Map<String, String> raw) {
        Map<String, String> translated = new LinkedHashMap<>(raw.size());

        for (Map.Entry<String, String> entry : raw.entrySet()) {
            translated.put(entry.getKey(), Messages.translateColors(entry.getValue()));
        }

        return translated;
    }

    private static Map<String, String> loadClasspathDefaults() {
        Map<String, String> defaults = new LinkedHashMap<>();

        try (InputStream stream = MessagesLoader.class.getResourceAsStream("/" + FILE_NAME)) {
            if (stream == null) {
                throw new IllegalStateException("bundled " + FILE_NAME + " missing from jar");
            }

            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(reader);
                for (String key : yaml.getKeys(false)) {
                    Object value = yaml.get(key);
                    if (value instanceof String text) {
                        defaults.put(key, text);
                    }
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException("failed to read bundled " + FILE_NAME, failure);
        }

        return Map.copyOf(defaults);
    }
}
