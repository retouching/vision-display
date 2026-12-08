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

package party.maigo.visiondisplay.plugin.storage;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.plugin.message.LogSanitizer;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;

/**
 * Loads, validates, restores and atomically saves command-created screens in {@code screens.yml} (P1, S8).
 *
 * <p>All writes run off the server thread with coalescing (at most one write waits; newer snapshots replace the
 * waiting one). A file that could not be parsed at startup is never overwritten, and invalid entries are logged once
 * and preserved untouched on subsequent saves. Thread-safe.
 */
public final class ScreenStorage {
    private static final String FILE_NAME = "screens.yml";
    private static final String TMP_FILE_NAME = "screens.yml.tmp";
    private static final Pattern SIZE_PATTERN = Pattern.compile("^([0-9]+)[xX]([0-9]+)$");
    private static final Pattern DURATION_PATTERN =
            Pattern.compile("^([0-9]+)\\s*(ms|s|m|h)$", Pattern.CASE_INSENSITIVE);

    private final Path dataFolder;
    private final Supplier<PluginSettings> settingsSupplier;
    private final Executor ioExecutor;
    private final System.Logger logger;
    private final BiConsumer<Path, String> atomicWriter;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition writeIdle = lock.newCondition();

    @GuardedBy("lock") private final Map<String, PersistedScreen> screens = new LinkedHashMap<>();

    @GuardedBy("lock") private final Map<String, Map<String, Object>> preservedInvalidEntries = new LinkedHashMap<>();

    @GuardedBy("lock") private boolean readFailed;

    @GuardedBy("lock") private boolean writeInProgress;

    @GuardedBy("lock") private @Nullable String pendingYaml;

    /**
     * Creates a screen storage backed by {@code dataFolder/screens.yml}.
     *
     * @param dataFolder the plugin data folder
     * @param settingsSupplier supplier of the active validated plugin settings
     * @param ioExecutor virtual-thread executor used for file writes and S8 confinement
     * @param logger the plugin logger
     */
    public ScreenStorage(
            Path dataFolder, Supplier<PluginSettings> settingsSupplier, Executor ioExecutor, System.Logger logger) {
        this(dataFolder, settingsSupplier, ioExecutor, logger, ScreenStorage::writeAtomic);
    }

    ScreenStorage(
            Path dataFolder,
            Supplier<PluginSettings> settingsSupplier,
            Executor ioExecutor,
            System.Logger logger,
            BiConsumer<Path, String> atomicWriter) {
        this.dataFolder = Objects.requireNonNull(dataFolder, "dataFolder");
        this.settingsSupplier = Objects.requireNonNull(settingsSupplier, "settingsSupplier");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.atomicWriter = Objects.requireNonNull(atomicWriter, "atomicWriter");
    }

    /** Loads and validates {@code screens.yml} at plugin startup. */
    public void load() {
        Path file = dataFolder.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException failure) {
            lock.lock();
            try {
                readFailed = true;
            } finally {
                lock.unlock();
            }

            logger.log(
                    System.Logger.Level.ERROR,
                    "Could not read screens.yml; starting without persisted screens and leaving the file untouched",
                    failure);
            return;
        }

        ConfigurationSection root = yaml.getConfigurationSection("screens");
        if (root == null) {
            return;
        }

        PluginSettings settings = settingsSupplier.get();

        lock.lock();
        try {
            for (String id : root.getKeys(false)) {
                ConfigurationSection entry = root.getConfigurationSection(id);
                if (entry == null) {
                    logger.log(
                            System.Logger.Level.WARNING,
                            "screens.yml: ignoring non-mapping entry \"{0}\"",
                            LogSanitizer.sanitizeForLog(id));
                    continue;
                }

                PersistedScreen parsed = parseEntry(id, entry, settings);
                if (parsed == null) {
                    preservedInvalidEntries.put(id, entry.getValues(true));
                } else {
                    screens.put(id.toLowerCase(Locale.ROOT), parsed);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /** Returns whether {@code screens.yml} failed to parse at startup. */
    public boolean isReadFailed() {
        lock.lock();
        try {
            return readFailed;
        } finally {
            lock.unlock();
        }
    }

    /** Returns an immutable snapshot of all valid persisted screens. */
    public List<PersistedScreen> screens() {
        lock.lock();
        try {
            return List.copyOf(screens.values());
        } finally {
            lock.unlock();
        }
    }

    /** Returns all persisted screens belonging to {@code worldName}. */
    public List<PersistedScreen> pendingScreensForWorld(String worldName) {
        Objects.requireNonNull(worldName, "worldName");

        List<PersistedScreen> matching = new ArrayList<>();

        lock.lock();
        try {
            for (PersistedScreen screen : screens.values()) {
                if (screen.worldName().equals(worldName)) {
                    matching.add(screen);
                }
            }
        } finally {
            lock.unlock();
        }

        return List.copyOf(matching);
    }

    /**
     * Restores all persisted screens whose worlds are currently loaded.
     *
     * @param screenCreator creates a screen owned by Vision Display from a {@link ScreenSpec}
     * @param worldLookup resolves a world name to its UUID, or {@code null} if unloaded
     * @param mediaRoot the plugin {@code media/} directory
     */
    public void restore(
            Function<ScreenSpec, Screen> screenCreator, Function<String, @Nullable UUID> worldLookup, Path mediaRoot) {
        Objects.requireNonNull(screenCreator, "screenCreator");
        Objects.requireNonNull(worldLookup, "worldLookup");
        Objects.requireNonNull(mediaRoot, "mediaRoot");

        for (PersistedScreen entry : screens()) {
            UUID worldId = worldLookup.apply(entry.worldName());
            if (worldId == null) {
                logger.log(
                        System.Logger.Level.INFO,
                        "World {0} is not loaded yet; keeping screen {1} pending",
                        LogSanitizer.sanitizeForLog(entry.worldName()),
                        LogSanitizer.sanitizeForLog(entry.id()));
                continue;
            }

            registerScreen(entry, worldId, screenCreator, mediaRoot);
        }
    }

    /** Restores persisted screens when their world finishes loading. */
    public void onWorldLoad(
            String worldName,
            UUID worldId,
            Function<ScreenSpec, Screen> screenCreator,
            ScreenService service,
            Path mediaRoot) {
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(worldId, "worldId");
        Objects.requireNonNull(screenCreator, "screenCreator");
        Objects.requireNonNull(service, "service");

        for (PersistedScreen entry : pendingScreensForWorld(worldName)) {
            if (service.screen(entry.id()).isEmpty()) {
                registerScreen(entry, worldId, screenCreator, mediaRoot);
            }
        }
    }

    /** Removes runtime screens in an unloading world while keeping them persisted in memory and on disk. */
    public void onWorldUnload(String worldName, ScreenService service) {
        Objects.requireNonNull(worldName, "worldName");
        Objects.requireNonNull(service, "service");

        for (PersistedScreen entry : pendingScreensForWorld(worldName)) {
            service.screen(entry.id()).ifPresent(Screen::remove);
        }
    }

    /** Records a newly created screen and schedules an asynchronous atomic save. */
    public void recordCreated(PersistedScreen screen) {
        Objects.requireNonNull(screen, "screen");

        lock.lock();
        try {
            screens.put(screen.id().toLowerCase(Locale.ROOT), screen);
        } finally {
            lock.unlock();
        }

        scheduleSave();
    }

    /** Updates the persisted global source of a command-created screen and schedules an async atomic save. */
    public void recordSourceUpdated(String id, PersistedSource source) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");

        boolean updated = false;

        lock.lock();
        try {
            String key = id.toLowerCase(Locale.ROOT);
            PersistedScreen existing = screens.get(key);
            if (existing != null) {
                screens.put(
                        key,
                        new PersistedScreen(
                                existing.id(),
                                existing.worldName(),
                                existing.originX(),
                                existing.originY(),
                                existing.originZ(),
                                existing.facing(),
                                existing.columns(),
                                existing.rows(),
                                source));
                updated = true;
            }
        } finally {
            lock.unlock();
        }

        if (updated) {
            scheduleSave();
        }
    }

    /** Removes a screen from persistence and schedules an async atomic save. */
    public void recordRemoved(String id) {
        Objects.requireNonNull(id, "id");

        boolean removed;

        lock.lock();
        try {
            removed = screens.remove(id.toLowerCase(Locale.ROOT)) != null;
        } finally {
            lock.unlock();
        }

        if (removed) {
            scheduleSave();
        }
    }

    private void registerScreen(
            PersistedScreen entry, UUID worldId, Function<ScreenSpec, Screen> screenCreator, Path mediaRoot) {
        PluginSettings settings = settingsSupplier.get();
        var geometry = new ScreenGeometry(
                worldId,
                entry.originX(),
                entry.originY(),
                entry.originZ(),
                entry.facing(),
                entry.columns(),
                entry.rows());
        ScreenSpec spec = ScreenSpec.builder(entry.id(), geometry)
                .viewDistance(settings.viewDistance())
                .updateDistance(settings.updateDistance())
                .build();

        Screen screen;
        try {
            screen = screenCreator.apply(spec);
        } catch (RuntimeException failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Could not restore screen " + LogSanitizer.sanitizeForLog(entry.id()),
                    failure);
            return;
        }

        PersistedSource source = entry.source();
        if (source != null) {
            applyPersistedSource(screen, source, mediaRoot);
        }
    }

    private void applyPersistedSource(Screen screen, PersistedSource source, Path mediaRoot) {
        switch (source) {
            case PersistedImageSource image ->
                ioExecutor.execute(() -> {
                    try {
                        Path confined = MediaPaths.confine(mediaRoot, image.file());
                        screen.setSource(ContentSource.image(confined, image.renderOptions()));
                    } catch (SourceRefusedException refused) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Restored screen {0} image refused: {1}",
                                LogSanitizer.sanitizeForLog(screen.id()),
                                LogSanitizer.sanitizeForLog(image.file()));
                    } catch (RuntimeException failure) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Could not restore source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                                failure);
                    }
                });
            case PersistedUrlSource url -> {
                try {
                    UrlTemplate template = UrlTemplate.parse(url.url());
                    screen.setSource(ContentSource.url(template, url.refresh(), url.renderOptions()));
                } catch (SourceRefusedException refused) {
                    logger.log(
                            System.Logger.Level.WARNING,
                            "Restored screen {0} URL refused",
                            LogSanitizer.sanitizeForLog(screen.id()));
                } catch (RuntimeException failure) {
                    logger.log(
                            System.Logger.Level.WARNING,
                            "Could not restore URL source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                            failure);
                }
            }
            case PersistedVideoSource video ->
                ioExecutor.execute(() -> {
                    try {
                        Path confined = MediaPaths.confine(mediaRoot, video.file());
                        screen.setSource(ContentSource.video(confined));
                        if (video.looping() != null) {
                            screen.playback().setLooping(video.looping());
                        }
                    } catch (SourceRefusedException refused) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Restored screen {0} video refused: {1}",
                                LogSanitizer.sanitizeForLog(screen.id()),
                                LogSanitizer.sanitizeForLog(video.file()));
                    } catch (RuntimeException failure) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "Could not restore video source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                                failure);
                    }
                });
        }
    }

    /**
     * Waits until any in-flight or coalesced {@code screens.yml} write completes, bounded by {@code deadlineNanos}
     * (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@code ticker}
     * @param ticker monotonic time source
     */
    public void drainWrites(long deadlineNanos, Ticker ticker) {
        Objects.requireNonNull(ticker, "ticker");

        lock.lock();
        try {
            while (writeInProgress) {
                long remainingNanos = deadlineNanos - ticker.nanos();
                if (remainingNanos <= 0L) {
                    logger.log(System.Logger.Level.WARNING, "screens.yml write was still running when stopped");
                    return;
                }
                writeIdle.awaitNanos(remainingNanos);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            lock.unlock();
        }
    }

    private void scheduleSave() {
        String snapshot;

        lock.lock();
        try {
            if (readFailed) {
                return;
            }

            snapshot = serializeLocked();
            if (writeInProgress) {
                pendingYaml = snapshot;
                return;
            }

            writeInProgress = true;
        } finally {
            lock.unlock();
        }

        try {
            ioExecutor.execute(() -> drainWrites(snapshot));
        } catch (RejectedExecutionException rejected) {
            lock.lock();
            try {
                writeInProgress = false;
                pendingYaml = null;
                writeIdle.signalAll();
            } finally {
                lock.unlock();
            }
            logger.log(System.Logger.Level.WARNING, "Failed to schedule screens.yml save: executor stopped", rejected);
        }
    }

    private void drainWrites(String firstSnapshot) {
        String current = firstSnapshot;

        while (true) {
            try {
                atomicWriter.accept(dataFolder.resolve(FILE_NAME), current);
            } catch (RuntimeException failure) {
                logger.log(System.Logger.Level.WARNING, "Failed to save screens.yml", failure);
            }

            lock.lock();
            try {
                if (pendingYaml == null) {
                    writeInProgress = false;
                    writeIdle.signalAll();
                    return;
                }

                current = pendingYaml;
                pendingYaml = null;
            } finally {
                lock.unlock();
            }
        }
    }

    @GuardedBy("lock") private String serializeLocked() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection root = yaml.createSection("screens");

        for (PersistedScreen screen : screens.values()) {
            ConfigurationSection section = root.createSection(screen.id());
            section.set("world", screen.worldName());
            section.set("origin", List.of(screen.originX(), screen.originY(), screen.originZ()));
            section.set("facing", screen.facing().name().toLowerCase(Locale.ROOT));
            section.set("size", screen.columns() + "x" + screen.rows());

            PersistedSource source = screen.source();
            if (source != null) {
                writeSource(section.createSection("source"), source);
            }
        }

        for (Map.Entry<String, Map<String, Object>> preserved : preservedInvalidEntries.entrySet()) {
            if (!root.contains(preserved.getKey())) {
                ConfigurationSection section = root.createSection(preserved.getKey());
                for (Map.Entry<String, Object> field : preserved.getValue().entrySet()) {
                    if (!(field.getValue() instanceof ConfigurationSection)) {
                        section.set(field.getKey(), field.getValue());
                    }
                }
            }
        }

        return yaml.saveToString();
    }

    private static void writeSource(ConfigurationSection section, PersistedSource source) {
        switch (source) {
            case PersistedImageSource image -> {
                section.set("type", "image");
                section.set("file", image.file());
                section.set("fit", image.fitMode().name().toLowerCase(Locale.ROOT));
                section.set("dither", image.ditherMode().name().toLowerCase(Locale.ROOT));
                section.set("alpha", image.alphaThreshold());
            }
            case PersistedUrlSource url -> {
                section.set("type", "url");
                section.set("url", url.url());
                if (!url.refresh().isZero()) {
                    section.set("refresh", formatDuration(url.refresh()));
                }
                section.set("fit", url.fitMode().name().toLowerCase(Locale.ROOT));
                section.set("dither", url.ditherMode().name().toLowerCase(Locale.ROOT));
                section.set("alpha", url.alphaThreshold());
            }
            case PersistedVideoSource video -> {
                section.set("type", "video");
                section.set("file", video.file());
                if (video.looping() != null) {
                    section.set("loop", video.looping());
                }
            }
        }
    }

    private @Nullable PersistedScreen parseEntry(String id, ConfigurationSection entry, PluginSettings settings) {
        String safeId = LogSanitizer.sanitizeForLog(id);

        if (!ScreenSpec.isValidId(id)) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: invalid screen id \"{0}\"", safeId);
            return null;
        }

        String world = entry.getString("world");
        if (world == null || world.isBlank()) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" missing world", safeId);
            return null;
        }

        List<?> origin = entry.getList("origin");
        if (origin == null || origin.size() != 3) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid origin", safeId);
            return null;
        }

        Integer x = parseIntElement(origin.get(0));
        Integer y = parseIntElement(origin.get(1));
        Integer z = parseIntElement(origin.get(2));
        if (x == null || y == null || z == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" non-integer origin", safeId);
            return null;
        }

        ScreenFacing facing = parseFacing(entry.getString("facing"));
        if (facing == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid facing", safeId);
            return null;
        }

        int[] size = parseSize(
                entry.getString("size"),
                settings.engine().maxScreenColumns(),
                settings.engine().maxScreenRows());
        if (size == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid size", safeId);
            return null;
        }

        PersistedSource source = null;

        if (entry.contains("source")) {
            ConfigurationSection sourceSec = entry.getConfigurationSection("source");
            if (sourceSec == null) {
                logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid source", safeId);
                return null;
            }

            source = parseSource(safeId, sourceSec);
            if (source == null) {
                return null;
            }
        }

        return new PersistedScreen(id, world, x, y, z, facing, size[0], size[1], source);
    }

    private @Nullable PersistedSource parseSource(String safeId, ConfigurationSection sourceSec) {
        String type = sourceSec.getString("type");
        if (type == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" missing source type", safeId);
            return null;
        }

        if ("video".equalsIgnoreCase(type)) {
            return parseVideoSource(safeId, sourceSec);
        }

        FitMode fit = parseFit(sourceSec.getString("fit"));
        DitherMode dither = parseDither(sourceSec.getString("dither"));
        Integer alpha = sourceSec.contains("alpha")
                ? parseIntElement(sourceSec.get("alpha"))
                : Integer.valueOf(RenderOptions.defaults().alphaThreshold());

        if (fit == null || dither == null || alpha == null || alpha < 0 || alpha > 255) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid render options", safeId);
            return null;
        }

        if ("image".equalsIgnoreCase(type)) {
            return parseImageSource(safeId, sourceSec, fit, dither, alpha);
        }
        if ("url".equalsIgnoreCase(type)) {
            return parseUrlSource(safeId, sourceSec, fit, dither, alpha);
        }

        logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" unsupported source type", safeId);
        return null;
    }

    private @Nullable PersistedSource parseVideoSource(String safeId, ConfigurationSection sourceSec) {
        String file = sourceSec.getString("file");
        if (file == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" missing video file", safeId);
            return null;
        }

        try {
            MediaPaths.validateRelativePath(file);
        } catch (SourceRefusedException refused) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid media path", safeId);
            return null;
        }

        Boolean looping = null;
        if (sourceSec.contains("loop")) {
            Object rawLoop = sourceSec.get("loop");
            if (rawLoop instanceof Boolean flag) {
                looping = flag;
            } else {
                logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid video loop flag", safeId);
                return null;
            }
        }

        return new PersistedVideoSource(file, looping);
    }

    private @Nullable PersistedSource parseImageSource(
            String safeId, ConfigurationSection sourceSec, FitMode fit, DitherMode dither, int alpha) {
        String file = sourceSec.getString("file");
        if (file == null) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" missing image file", safeId);
            return null;
        }

        try {
            MediaPaths.validateRelativePath(file);
        } catch (SourceRefusedException refused) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid media path", safeId);
            return null;
        }

        return new PersistedImageSource(file, fit, dither, alpha);
    }

    private @Nullable PersistedSource parseUrlSource(
            String safeId, ConfigurationSection sourceSec, FitMode fit, DitherMode dither, int alpha) {
        String rawUrl = sourceSec.getString("url");
        if (rawUrl == null || rawUrl.isBlank()) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" missing URL", safeId);
            return null;
        }

        UrlTemplate template;
        try {
            template = UrlTemplate.parse(rawUrl);
        } catch (SourceRefusedException refused) {
            logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid URL", safeId);
            return null;
        }

        Duration refresh = Duration.ZERO;
        if (sourceSec.contains("refresh")) {
            refresh = parseDuration(sourceSec.getString("refresh"));
            if (refresh == null) {
                logger.log(System.Logger.Level.WARNING, "screens.yml: screen \"{0}\" invalid refresh duration", safeId);
                return null;
            }
        }

        return new PersistedUrlSource(template.raw(), refresh, fit, dither, alpha);
    }

    private static @Nullable Duration parseDuration(@Nullable String raw) {
        if (raw == null) {
            return null;
        }

        String trimmed = raw.trim();
        if ("0".equals(trimmed) || "0s".equalsIgnoreCase(trimmed) || "0ms".equalsIgnoreCase(trimmed)) {
            return Duration.ZERO;
        }

        Matcher matcher = DURATION_PATTERN.matcher(trimmed);
        if (!matcher.matches()) {
            return null;
        }

        try {
            long amount = Long.parseLong(matcher.group(1));
            long multiplier = switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
                case "ms" -> 1L;
                case "s" -> 1_000L;
                case "m" -> 60_000L;
                case "h" -> 3_600_000L;
                default -> throw new IllegalStateException("unexpected duration unit");
            };

            return Duration.ofMillis(Math.multiplyExact(amount, multiplier));
        } catch (ArithmeticException | NumberFormatException overflow) {
            return null;
        }
    }

    private static String formatDuration(Duration duration) {
        long millis = duration.toMillis();
        if (millis % 1_000L == 0L) {
            return (millis / 1_000L) + "s";
        }

        return millis + "ms";
    }

    private static @Nullable Integer parseIntElement(@Nullable Object raw) {
        if (raw == null || raw instanceof Boolean) {
            return null;
        }

        try {
            return Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static @Nullable ScreenFacing parseFacing(@Nullable String raw) {
        if (raw == null) {
            return null;
        }

        try {
            return ScreenFacing.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static int @Nullable [] parseSize(@Nullable String raw, int maxColumns, int maxRows) {
        if (raw == null) {
            return null;
        }

        Matcher matcher = SIZE_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }

        try {
            int cols = Integer.parseInt(matcher.group(1));
            int rows = Integer.parseInt(matcher.group(2));
            if (cols < 1 || cols > maxColumns || rows < 1 || rows > maxRows) {
                return null;
            }
            return new int[] {cols, rows};
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    private static @Nullable FitMode parseFit(@Nullable String raw) {
        if (raw == null) {
            return RenderOptions.defaults().fitMode();
        }

        try {
            return FitMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static @Nullable DitherMode parseDither(@Nullable String raw) {
        if (raw == null) {
            return RenderOptions.defaults().ditherMode();
        }

        try {
            return DitherMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static void writeAtomic(Path target, String content) {
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            Path tmp = target.resolveSibling(TMP_FILE_NAME);
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

            try (FileChannel channel = FileChannel.open(
                    tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }

            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
