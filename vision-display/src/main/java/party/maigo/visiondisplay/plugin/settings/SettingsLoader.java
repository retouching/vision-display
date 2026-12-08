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

package party.maigo.visiondisplay.plugin.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.viewer.ByteBudget;
import party.maigo.visiondisplay.media.MediaSettings;
import party.maigo.visiondisplay.media.url.UrlSettings;
import party.maigo.visiondisplay.plugin.message.LogSanitizer;

/**
 * Reads and validates {@code config.yml} into immutable {@link PluginSettings} records (L15, S15).
 *
 * <p>Raw values are parsed from text with exact arithmetic; {@code 0}, negative values, {@code unlimited}, empty
 * strings, overflows and values exceeding hard ceilings are rejected.
 */
public final class SettingsLoader {
    private static final String FILE_NAME = "config.yml";
    private static final long MIN_TOTAL_MEMORY_BYTES = 1024L * 1024;
    private static final Pattern BYTE_SIZE_PATTERN =
            Pattern.compile("^([0-9]+)\\s*(B|KB|MB|GB|KIB|MIB|GIB)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION_PATTERN =
            Pattern.compile("^([0-9]+)\\s*(ms|s|m|h)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCREEN_SIZE_PATTERN = Pattern.compile("^([0-9]+)[xX]([0-9]+)$");

    private static final Set<String> TOP_SECTIONS = Set.of("engine", "limits", "url");
    private static final Set<String> ENGINE_KEYS = Set.of(
            "max-fps",
            "broadcast-threads",
            "media-threads",
            "view-distance",
            "update-distance",
            "bandwidth-per-viewer",
            "bandwidth-total",
            "map-id-start");
    private static final Set<String> LIMITS_KEYS = Set.of(
            "max-screen-size",
            "max-screens",
            "max-image-pixels",
            "max-local-file-bytes",
            "max-gif-frames",
            "max-animation-memory",
            "max-total-memory");
    private static final Set<String> URL_KEYS = Set.of(
            "max-download",
            "connect-timeout",
            "timeout",
            "max-redirects",
            "max-concurrent",
            "max-concurrent-per-host",
            "min-refresh",
            "allowed-hosts",
            "allowed-internal-hosts");

    private SettingsLoader() {}

    /**
     * Outcome of reading and validating {@code config.yml}.
     *
     * @param settings the validated settings (defaults applied for omitted or invalid engine keys)
     * @param limitErrors errors in {@code limits} or {@code url} keys (fatal at startup and reload)
     * @param engineErrors errors in {@code engine} keys or missing/unparseable file (warning at startup, fatal at
     *     reload)
     * @param warnings non-fatal warnings such as unknown keys
     */
    public record LoadResult(
            PluginSettings settings, List<String> limitErrors, List<String> engineErrors, List<String> warnings) {
        /** Copies lists defensively. */
        public LoadResult {
            Objects.requireNonNull(settings, "settings");
            limitErrors = List.copyOf(limitErrors);
            engineErrors = List.copyOf(engineErrors);
            warnings = List.copyOf(warnings);
        }

        /** Returns whether any limit or engine error occurred. */
        public boolean hasErrors() {
            return !limitErrors.isEmpty() || !engineErrors.isEmpty();
        }

        /** Returns all errors combined (limit errors first, then engine errors). */
        public List<String> allErrors() {
            List<String> combined = new ArrayList<>(limitErrors.size() + engineErrors.size());
            combined.addAll(limitErrors);
            combined.addAll(engineErrors);

            return List.copyOf(combined);
        }
    }

    /**
     * Loads and validates {@code config.yml} from {@code dataFolder}.
     *
     * @param dataFolder the plugin data folder
     * @return the validation result
     */
    public static LoadResult load(Path dataFolder) {
        Objects.requireNonNull(dataFolder, "dataFolder");

        Path file = dataFolder.resolve(FILE_NAME);
        List<String> limitErrors = new ArrayList<>();
        List<String> engineErrors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (!Files.isRegularFile(file)) {
            engineErrors.add(FILE_NAME + ": file not found");
            return new LoadResult(PluginSettings.defaults(), limitErrors, engineErrors, warnings);
        }

        YamlConfiguration yaml = new YamlConfiguration();

        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException failure) {
            limitErrors.add(FILE_NAME + ": could not parse YAML");
            return new LoadResult(PluginSettings.defaults(), limitErrors, engineErrors, warnings);
        }

        warnUnknownTopKeys(yaml, warnings);
        ConfigurationSection engineSec = sectionOrError(yaml, "engine", engineErrors);
        ConfigurationSection limitsSec = sectionOrError(yaml, "limits", limitErrors);
        ConfigurationSection urlSec = sectionOrError(yaml, "url", limitErrors);

        int maxFps = readInt(
                engineSec,
                "engine.max-fps",
                "max-fps",
                1,
                EngineSettings.MAX_FPS_CEILING,
                EngineSettings.DEFAULT_MAX_FPS,
                engineErrors);
        int broadcastThreads = readInt(
                engineSec,
                "engine.broadcast-threads",
                "broadcast-threads",
                1,
                EngineSettings.BROADCAST_THREADS_CEILING,
                EngineSettings.DEFAULT_BROADCAST_THREADS,
                engineErrors);
        int mediaThreads = readInt(
                engineSec,
                "engine.media-threads",
                "media-threads",
                1,
                MediaSettings.MEDIA_THREADS_CEILING,
                MediaSettings.DEFAULT_MEDIA_THREADS,
                engineErrors);
        int viewDistance = readInt(
                engineSec,
                "engine.view-distance",
                "view-distance",
                1,
                PluginSettings.VIEW_DISTANCE_CEILING,
                PluginSettings.DEFAULT_VIEW_DISTANCE,
                engineErrors);
        int updateDistance = readInt(
                engineSec,
                "engine.update-distance",
                "update-distance",
                1,
                PluginSettings.UPDATE_DISTANCE_CEILING,
                PluginSettings.DEFAULT_UPDATE_DISTANCE,
                engineErrors);
        long bandwidthPerViewer = readBytes(
                engineSec,
                "engine.bandwidth-per-viewer",
                "bandwidth-per-viewer",
                ByteBudget.MIN_CAPACITY_BYTES,
                EngineSettings.BANDWIDTH_PER_VIEWER_CEILING,
                EngineSettings.DEFAULT_BANDWIDTH_PER_VIEWER_BYTES,
                engineErrors);
        long bandwidthTotal = readBytes(
                engineSec,
                "engine.bandwidth-total",
                "bandwidth-total",
                ByteBudget.MIN_CAPACITY_BYTES,
                EngineSettings.BANDWIDTH_TOTAL_CEILING,
                EngineSettings.DEFAULT_BANDWIDTH_TOTAL_BYTES,
                engineErrors);
        int mapIdStart = readInt(
                engineSec,
                "engine.map-id-start",
                "map-id-start",
                0,
                Integer.MAX_VALUE,
                EngineSettings.DEFAULT_MAP_ID_START,
                engineErrors);

        if (updateDistance > viewDistance) {
            engineErrors.add(FILE_NAME
                    + ": engine.update-distance must be at most engine.view-distance ("
                    + viewDistance
                    + "), found \""
                    + updateDistance
                    + "\"");
            updateDistance = Math.min(PluginSettings.DEFAULT_UPDATE_DISTANCE, viewDistance);
        }

        int[] screenSize = readScreenSize(
                limitsSec,
                "limits.max-screen-size",
                "max-screen-size",
                EngineSettings.MAX_SCREEN_DIMENSION_CEILING,
                EngineSettings.DEFAULT_MAX_SCREEN_COLUMNS,
                EngineSettings.DEFAULT_MAX_SCREEN_ROWS,
                limitErrors);
        int maxScreens = readInt(
                limitsSec,
                "limits.max-screens",
                "max-screens",
                1,
                EngineSettings.MAX_SCREENS_CEILING,
                EngineSettings.DEFAULT_MAX_SCREENS,
                limitErrors);
        int maxImagePixels = readInt(
                limitsSec,
                "limits.max-image-pixels",
                "max-image-pixels",
                1,
                MediaSettings.MAX_IMAGE_PIXELS_CEILING,
                MediaSettings.DEFAULT_MAX_IMAGE_PIXELS,
                limitErrors);
        long maxLocalFileBytes = readBytes(
                limitsSec,
                "limits.max-local-file-bytes",
                "max-local-file-bytes",
                1L,
                MediaSettings.MAX_LOCAL_FILE_BYTES_CEILING,
                MediaSettings.DEFAULT_MAX_LOCAL_FILE_BYTES,
                limitErrors);
        int maxGifFrames = readInt(
                limitsSec,
                "limits.max-gif-frames",
                "max-gif-frames",
                1,
                MediaSettings.MAX_GIF_FRAMES_CEILING,
                MediaSettings.DEFAULT_MAX_GIF_FRAMES,
                limitErrors);
        long maxAnimationMemory = readBytes(
                limitsSec,
                "limits.max-animation-memory",
                "max-animation-memory",
                1L,
                MediaSettings.MAX_ANIMATION_MEMORY_CEILING,
                MediaSettings.DEFAULT_MAX_ANIMATION_MEMORY_BYTES,
                limitErrors);
        long maxTotalMemory = readBytes(
                limitsSec,
                "limits.max-total-memory",
                "max-total-memory",
                MIN_TOTAL_MEMORY_BYTES,
                EngineSettings.MAX_TOTAL_MEMORY_CEILING,
                EngineSettings.DEFAULT_MAX_TOTAL_MEMORY_BYTES,
                limitErrors);

        UrlSettings urlSettings = readUrlSettings(urlSec, limitErrors);

        if (engineSec != null) {
            warnUnknownSectionKeys(engineSec, "engine", ENGINE_KEYS, warnings);
        }
        if (limitsSec != null) {
            warnUnknownSectionKeys(limitsSec, "limits", LIMITS_KEYS, warnings);
        }
        if (urlSec != null) {
            warnUnknownSectionKeys(urlSec, "url", URL_KEYS, warnings);
        }

        var engineSettings = new EngineSettings(
                maxFps,
                broadcastThreads,
                bandwidthPerViewer,
                bandwidthTotal,
                maxTotalMemory,
                maxScreens,
                screenSize[0],
                screenSize[1],
                mapIdStart,
                EngineSettings.DEFAULT_GROUP_GRACE);
        var mediaSettings = new MediaSettings(
                maxImagePixels, maxLocalFileBytes, mediaThreads, maxTotalMemory, maxGifFrames, maxAnimationMemory);
        var settings = new PluginSettings(engineSettings, mediaSettings, urlSettings, viewDistance, updateDistance);

        return new LoadResult(settings, limitErrors, engineErrors, warnings);
    }

    /**
     * Loads {@code config.yml} at plugin startup.
     *
     * <p>Logs all warnings and errors. Any error in {@code limits} (or unparseable YAML) throws
     * {@link IllegalStateException} so the plugin refuses to start with unreadable limits. Invalid {@code engine} keys
     * fall back to their defaults with a warning.
     *
     * @param dataFolder the plugin data folder
     * @param logger the plugin logger
     * @return the validated settings
     * @throws IllegalStateException if any limit key or YAML syntax is invalid
     */
    public static PluginSettings loadForStartup(Path dataFolder, System.Logger logger) {
        Objects.requireNonNull(dataFolder, "dataFolder");
        Objects.requireNonNull(logger, "logger");

        LoadResult result = load(dataFolder);

        for (String warning : result.warnings()) {
            logger.log(System.Logger.Level.WARNING, "{0}", warning);
        }
        for (String error : result.engineErrors()) {
            logger.log(System.Logger.Level.WARNING, "{0}", error);
        }

        if (!result.limitErrors().isEmpty()) {
            for (String error : result.limitErrors()) {
                logger.log(System.Logger.Level.ERROR, "{0}", error);
            }

            throw new IllegalStateException(
                    "Invalid config.yml limits: " + result.limitErrors().getFirst());
        }

        return result.settings();
    }

    private static void warnUnknownTopKeys(YamlConfiguration yaml, List<String> warnings) {
        for (String key : yaml.getKeys(false)) {
            if (!TOP_SECTIONS.contains(key)) {
                warnings.add(FILE_NAME + ": unknown key \"" + LogSanitizer.sanitizeForLog(key) + "\"");
            }
        }
    }

    private static void warnUnknownSectionKeys(
            ConfigurationSection section, String prefix, Set<String> allowed, List<String> warnings) {
        for (String key : section.getKeys(false)) {
            if (!allowed.contains(key)) {
                warnings.add(FILE_NAME + ": unknown key \"" + prefix + "." + LogSanitizer.sanitizeForLog(key) + "\"");
            }
        }
    }

    private static @Nullable ConfigurationSection sectionOrError(
            YamlConfiguration yaml, String name, List<String> errors) {
        if (!yaml.contains(name)) {
            return null;
        }

        Object raw = yaml.get(name);
        if (raw instanceof ConfigurationSection section) {
            return section;
        }

        errors.add(formatError(name, "a YAML mapping", raw));
        return null;
    }

    private static int readInt(
            @Nullable ConfigurationSection section,
            String fullKey,
            String key,
            int min,
            int max,
            int defaultValue,
            List<String> errors) {
        if (section == null || !section.contains(key)) {
            return defaultValue;
        }

        Object raw = section.get(key);
        String text = scalarText(raw);
        if (text == null) {
            errors.add(formatError(fullKey, "an integer between " + min + " and " + max, raw));
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(text);

            if (parsed < min || parsed > max) {
                errors.add(formatError(fullKey, "an integer between " + min + " and " + max, raw));
                return defaultValue;
            }

            return parsed;
        } catch (NumberFormatException invalid) {
            errors.add(formatError(fullKey, "an integer between " + min + " and " + max, raw));
            return defaultValue;
        }
    }

    private static long readBytes(
            @Nullable ConfigurationSection section,
            String fullKey,
            String key,
            long minBytes,
            long maxBytes,
            long defaultValue,
            List<String> errors) {
        if (section == null || !section.contains(key)) {
            return defaultValue;
        }

        Object raw = section.get(key);
        String text = scalarText(raw);
        if (text == null) {
            errors.add(formatError(fullKey, byteRangeDescription(minBytes, maxBytes), raw));
            return defaultValue;
        }

        Matcher matcher = BYTE_SIZE_PATTERN.matcher(text);
        if (!matcher.matches()) {
            errors.add(formatError(fullKey, byteRangeDescription(minBytes, maxBytes), raw));
            return defaultValue;
        }

        try {
            long amount = Long.parseLong(matcher.group(1));
            long multiplier = unitMultiplier(matcher.group(2));
            long bytes = Math.multiplyExact(amount, multiplier);

            if (bytes < minBytes || bytes > maxBytes) {
                errors.add(formatError(fullKey, byteRangeDescription(minBytes, maxBytes), raw));
                return defaultValue;
            }

            return bytes;
        } catch (ArithmeticException | NumberFormatException overflow) {
            errors.add(formatError(fullKey, byteRangeDescription(minBytes, maxBytes), raw));
            return defaultValue;
        }
    }

    private static int[] readScreenSize(
            @Nullable ConfigurationSection section,
            String fullKey,
            String key,
            int maxDimension,
            int defaultCols,
            int defaultRows,
            List<String> errors) {
        if (section == null || !section.contains(key)) {
            return new int[] {defaultCols, defaultRows};
        }

        Object raw = section.get(key);
        String text = scalarText(raw);
        if (text == null) {
            errors.add(formatError(fullKey, "<columns>x<rows> up to " + maxDimension + "x" + maxDimension, raw));
            return new int[] {defaultCols, defaultRows};
        }

        Matcher matcher = SCREEN_SIZE_PATTERN.matcher(text);
        if (!matcher.matches()) {
            errors.add(formatError(fullKey, "<columns>x<rows> up to " + maxDimension + "x" + maxDimension, raw));
            return new int[] {defaultCols, defaultRows};
        }

        try {
            int cols = Integer.parseInt(matcher.group(1));
            int rows = Integer.parseInt(matcher.group(2));

            if (cols < 1 || cols > maxDimension || rows < 1 || rows > maxDimension) {
                errors.add(formatError(fullKey, "<columns>x<rows> up to " + maxDimension + "x" + maxDimension, raw));
                return new int[] {defaultCols, defaultRows};
            }

            return new int[] {cols, rows};
        } catch (NumberFormatException overflow) {
            errors.add(formatError(fullKey, "<columns>x<rows> up to " + maxDimension + "x" + maxDimension, raw));
            return new int[] {defaultCols, defaultRows};
        }
    }

    private static @Nullable String scalarText(@Nullable Object raw) {
        if (raw == null || raw instanceof Boolean || raw instanceof ConfigurationSection || raw instanceof List<?>) {
            return null;
        }

        String trimmed = raw.toString().trim();

        return trimmed.isEmpty() ? null : trimmed;
    }

    private static long unitMultiplier(String unit) {
        return switch (unit.toUpperCase(Locale.ROOT)) {
            case "B" -> 1L;
            case "KB", "KIB" -> 1024L;
            case "MB", "MIB" -> 1024L * 1024L;
            case "GB", "GIB" -> 1024L * 1024L * 1024L;
            default -> throw new IllegalStateException("unexpected unit: " + unit);
        };
    }

    private static String byteRangeDescription(long minBytes, long maxBytes) {
        return "a positive byte size with unit (B, KB, MB, GB) between " + minBytes + "B and " + maxBytes + "B";
    }

    private static UrlSettings readUrlSettings(@Nullable ConfigurationSection urlSec, List<String> limitErrors) {
        long maxDownload = readBytes(
                urlSec,
                "url.max-download",
                "max-download",
                1L,
                UrlSettings.MAX_DOWNLOAD_CEILING,
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                limitErrors);
        Duration connectTimeout = readDuration(
                urlSec,
                "url.connect-timeout",
                "connect-timeout",
                UrlSettings.CONNECT_TIMEOUT_CEILING,
                UrlSettings.DEFAULT_CONNECT_TIMEOUT,
                limitErrors);
        Duration timeout = readDuration(
                urlSec,
                "url.timeout",
                "timeout",
                UrlSettings.TIMEOUT_CEILING,
                UrlSettings.DEFAULT_TIMEOUT,
                limitErrors);
        int maxRedirects = readInt(
                urlSec,
                "url.max-redirects",
                "max-redirects",
                1,
                UrlSettings.MAX_REDIRECTS_CEILING,
                UrlSettings.DEFAULT_MAX_REDIRECTS,
                limitErrors);
        int maxConcurrent = readInt(
                urlSec,
                "url.max-concurrent",
                "max-concurrent",
                1,
                UrlSettings.MAX_CONCURRENT_CEILING,
                UrlSettings.DEFAULT_MAX_CONCURRENT,
                limitErrors);
        int maxConcurrentPerHost = readInt(
                urlSec,
                "url.max-concurrent-per-host",
                "max-concurrent-per-host",
                1,
                UrlSettings.MAX_CONCURRENT_PER_HOST_CEILING,
                UrlSettings.DEFAULT_MAX_CONCURRENT_PER_HOST,
                limitErrors);
        Duration minRefresh = readDuration(
                urlSec,
                "url.min-refresh",
                "min-refresh",
                UrlSettings.MIN_REFRESH_CEILING,
                UrlSettings.DEFAULT_MIN_REFRESH,
                limitErrors);
        Set<String> allowedHosts = readHostList(urlSec, "url.allowed-hosts", "allowed-hosts", limitErrors);
        Set<String> allowedInternalHosts =
                readHostList(urlSec, "url.allowed-internal-hosts", "allowed-internal-hosts", limitErrors);

        return new UrlSettings(
                maxDownload,
                connectTimeout,
                timeout,
                maxRedirects,
                maxConcurrent,
                maxConcurrentPerHost,
                minRefresh,
                allowedHosts,
                allowedInternalHosts);
    }

    private static Duration readDuration(
            @Nullable ConfigurationSection section,
            String fullKey,
            String key,
            Duration ceiling,
            Duration defaultValue,
            List<String> errors) {
        if (section == null || !section.contains(key)) {
            return defaultValue;
        }

        Object raw = section.get(key);
        String text = scalarText(raw);
        if (text == null) {
            errors.add(formatError(fullKey, durationRangeDescription(ceiling), raw));
            return defaultValue;
        }

        Matcher matcher = DURATION_PATTERN.matcher(text);
        if (!matcher.matches()) {
            errors.add(formatError(fullKey, durationRangeDescription(ceiling), raw));
            return defaultValue;
        }

        try {
            long amount = Long.parseLong(matcher.group(1));
            long millis = Math.multiplyExact(amount, durationUnitMillis(matcher.group(2)));
            if (millis < 1L || millis > ceiling.toMillis()) {
                errors.add(formatError(fullKey, durationRangeDescription(ceiling), raw));
                return defaultValue;
            }

            return Duration.ofMillis(millis);
        } catch (ArithmeticException | NumberFormatException overflow) {
            errors.add(formatError(fullKey, durationRangeDescription(ceiling), raw));
            return defaultValue;
        }
    }

    private static Set<String> readHostList(
            @Nullable ConfigurationSection section, String fullKey, String key, List<String> errors) {
        if (section == null || !section.contains(key)) {
            return Set.of();
        }

        Object raw = section.get(key);
        if (!(raw instanceof List<?> list)) {
            errors.add(formatError(fullKey, "a YAML list of exact host names", raw));
            return Set.of();
        }

        Set<String> hosts = new LinkedHashSet<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text)) {
                errors.add(formatError(fullKey, "exact host names without wildcards or ports", item));
                continue;
            }

            try {
                hosts.add(UrlSettings.normalizeHost(text));
            } catch (IllegalArgumentException invalid) {
                errors.add(formatError(fullKey, "exact host names without wildcards or ports", text));
            }
        }

        return Set.copyOf(hosts);
    }

    private static long durationUnitMillis(String unit) {
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "ms" -> 1L;
            case "s" -> 1_000L;
            case "m" -> 60_000L;
            case "h" -> 3_600_000L;
            default -> throw new IllegalStateException("unexpected duration unit: " + unit);
        };
    }

    private static String durationRangeDescription(Duration ceiling) {
        return "a positive duration with unit (ms, s, m, h) up to " + ceiling.toSeconds() + "s";
    }

    private static String formatError(String key, String allowed, @Nullable Object raw) {
        String found = raw == null ? "" : LogSanitizer.sanitizeForLog(raw.toString());

        return FILE_NAME + ": " + key + " must be " + allowed + ", found \"" + found + "\"";
    }
}
