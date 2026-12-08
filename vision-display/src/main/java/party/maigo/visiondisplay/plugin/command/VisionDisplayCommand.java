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

package party.maigo.visiondisplay.plugin.command;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.CustomSource;
import party.maigo.visiondisplay.api.source.ImageSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.api.source.UrlSource;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.api.source.VideoSource;
import party.maigo.visiondisplay.plugin.message.LogSanitizer;
import party.maigo.visiondisplay.plugin.message.Messages;
import party.maigo.visiondisplay.plugin.message.Reply;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;
import party.maigo.visiondisplay.plugin.storage.MediaFileIndex;
import party.maigo.visiondisplay.plugin.storage.MediaPaths;
import party.maigo.visiondisplay.plugin.storage.PersistedScreen;
import party.maigo.visiondisplay.plugin.storage.PersistedSource;
import party.maigo.visiondisplay.plugin.storage.ScreenStorage;

/**
 * Dispatcher and tab completer for {@code /visiondisplay} ({@code /vd}) (L4, P1, S8, S12, S19).
 *
 * <p>Reaches the engine solely through {@link ScreenService} and {@link Screen}. All command exceptions end here so
 * Bukkit never receives an unhandled exception from the plugin.
 */
public final class VisionDisplayCommand implements CommandExecutor, TabCompleter {
    static final String ADMIN_PERMISSION = "visiondisplay.admin";

    private static final String PERM_CREATE = "visiondisplay.command.create";
    private static final String PERM_REMOVE = "visiondisplay.command.remove";
    private static final String PERM_LIST = "visiondisplay.command.list";
    private static final String PERM_INFO = "visiondisplay.command.info";
    private static final String PERM_SOURCE = "visiondisplay.command.source";
    private static final String PERM_PLAYER = "visiondisplay.command.player";
    private static final String PERM_REFRESH = "visiondisplay.command.refresh";
    private static final String PERM_PLAY = "visiondisplay.command.play";
    private static final String PERM_PAUSE = "visiondisplay.command.pause";
    private static final String PERM_SEEK = "visiondisplay.command.seek";
    private static final String PERM_PROFILE = "visiondisplay.command.profile";
    private static final String PERM_RELOAD = "visiondisplay.command.reload";

    private static final Duration DEFAULT_PROFILE_DURATION = Duration.ofSeconds(15);
    private static final Duration MIN_PROFILE_DURATION = Duration.ofSeconds(1);
    private static final Duration MAX_PROFILE_DURATION = Duration.ofSeconds(60);
    private static final List<String> PROFILE_DURATION_SUGGESTIONS = List.of("5s", "15s", "30s", "60s");

    private static final String ROOT_USAGE =
            "/vd <create|remove|list|info|source|player|refresh|play|pause|seek|profile|reload>";
    private static final double TARGET_RANGE_BLOCKS = 10.0;
    private static final List<String> SUBCOMMANDS = List.of(
            "create", "remove", "list", "info", "source", "player", "refresh", "play", "pause", "seek", "profile",
            "reload");
    private static final List<String> SOURCE_TYPES = List.of("image", "url", "video");
    private static final List<String> VIDEO_OPTION_SUGGESTIONS = List.of("loop=true", "loop=false");
    private static final List<String> PLAYER_ACTIONS = List.of("set", "clear");
    private static final List<String> OPTION_SUGGESTIONS = List.of(
            "fit=fit",
            "fit=fill",
            "fit=stretch",
            "dither=none",
            "dither=bayer",
            "dither=blue_noise",
            "dither=floyd_steinberg",
            "alpha=128");
    private static final List<String> URL_OPTION_SUGGESTIONS = List.of(
            "refresh=30s",
            "fit=fit",
            "fit=fill",
            "fit=stretch",
            "dither=none",
            "dither=bayer",
            "dither=blue_noise",
            "dither=floyd_steinberg",
            "alpha=128");

    private final Function<ScreenSpec, Screen> screenCreator;
    private final ScreenService service;
    private final ScreenStorage storage;
    private final Path mediaRoot;
    private final MediaFileIndex mediaIndex;
    private final Supplier<PluginSettings> settingsSupplier;
    private final Supplier<Messages> messagesSupplier;
    private final Function<CommandSender, Reply> replyFactory;
    private final Executor ioExecutor;
    private final Consumer<Reply> reloadAction;
    private final BiFunction<String, Duration, CompletableFuture<ProfileReport>> screenProfiler;
    private final Function<String, Optional<UUID>> playerResolver;
    private final Supplier<List<String>> onlinePlayerNames;
    private final System.Logger logger;

    /**
     * Creates the {@code /vd} command dispatcher.
     *
     * @param screenCreator creates a screen owned by Vision Display from a {@link ScreenSpec}
     * @param service the public screen service
     * @param storage persisted screen storage
     * @param mediaRoot the plugin {@code media/} directory
     * @param mediaIndex in-memory snapshot of media file names for tab completion
     * @param settingsSupplier supplier of current validated settings
     * @param messagesSupplier supplier of current translated messages
     * @param replyFactory creates thread-safe reply handles for Bukkit command senders
     * @param ioExecutor virtual-thread executor used for S8 path confinement
     * @param reloadAction reloads {@code config.yml} and {@code messages.yml} off the server thread
     * @param screenProfiler starts a bounded performance profile for a screen
     * @param playerResolver resolves a player name or UUID string to a {@link UUID} without blocking
     * @param onlinePlayerNames supplies current online player names for tab completion
     * @param logger the plugin logger
     */
    public VisionDisplayCommand(
            Function<ScreenSpec, Screen> screenCreator,
            ScreenService service,
            ScreenStorage storage,
            Path mediaRoot,
            MediaFileIndex mediaIndex,
            Supplier<PluginSettings> settingsSupplier,
            Supplier<Messages> messagesSupplier,
            Function<CommandSender, Reply> replyFactory,
            Executor ioExecutor,
            Consumer<Reply> reloadAction,
            BiFunction<String, Duration, CompletableFuture<ProfileReport>> screenProfiler,
            Function<String, Optional<UUID>> playerResolver,
            Supplier<List<String>> onlinePlayerNames,
            System.Logger logger) {
        this.screenCreator = Objects.requireNonNull(screenCreator, "screenCreator");
        this.service = Objects.requireNonNull(service, "service");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.mediaRoot = Objects.requireNonNull(mediaRoot, "mediaRoot");
        this.mediaIndex = Objects.requireNonNull(mediaIndex, "mediaIndex");
        this.settingsSupplier = Objects.requireNonNull(settingsSupplier, "settingsSupplier");
        this.messagesSupplier = Objects.requireNonNull(messagesSupplier, "messagesSupplier");
        this.replyFactory = Objects.requireNonNull(replyFactory, "replyFactory");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.reloadAction = Objects.requireNonNull(reloadAction, "reloadAction");
        this.screenProfiler = Objects.requireNonNull(screenProfiler, "screenProfiler");
        this.playerResolver = Objects.requireNonNull(playerResolver, "playerResolver");
        this.onlinePlayerNames = Objects.requireNonNull(onlinePlayerNames, "onlinePlayerNames");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Reply reply = replyFactory.apply(sender);
        CommandActor actor = sender instanceof Player player
                ? CommandActor.player(
                        player.getUniqueId(), sender::hasPermission, () -> rayTracePlacement(player), reply)
                : CommandActor.console(sender::hasPermission, reply);

        execute(actor, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return tabComplete(sender::hasPermission, args);
    }

    void execute(CommandActor actor, String[] args) {
        Messages messages = messagesSupplier.get();

        try {
            if (args.length == 0) {
                actor.reply().send(messages.usage(ROOT_USAGE));
                return;
            }

            String subcommand = args[0].toLowerCase(Locale.ROOT);

            switch (subcommand) {
                case "create" -> handleCreate(actor, args, messages);
                case "remove" -> handleRemove(actor, args, messages);
                case "list" -> handleList(actor, messages);
                case "info" -> handleInfo(actor, args, messages);
                case "source" -> handleSource(actor, args, messages);
                case "player" -> handlePlayer(actor, args, messages);
                case "refresh" -> handleRefresh(actor, args, messages);
                case "play" -> handlePlay(actor, args, messages);
                case "pause" -> handlePause(actor, args, messages);
                case "seek" -> handleSeek(actor, args, messages);
                case "profile" -> handleProfile(actor, args, messages);
                case "reload" -> handleReload(actor, messages);
                default -> actor.reply().send(messages.unknownSubcommand(args[0], ROOT_USAGE));
            }
        } catch (VisionDisplayException failure) {
            String reason = failure.getMessage() != null ? failure.getMessage() : "refused";
            logger.log(System.Logger.Level.DEBUG, "Command refused: {0}", LogSanitizer.sanitizeForLog(reason));
            actor.reply().send(messages.commandError(reason));
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "Unexpected error while running /vd command", failure);
            actor.reply().send(messages.commandError("internal error"));
        }
    }

    List<String> tabComplete(Predicate<String> permissionCheck, String[] args) {
        if (args.length == 0) {
            return List.of();
        }

        if (args.length == 1) {
            List<String> allowed = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (hasSubcommandPermission(permissionCheck, sub)) {
                    allowed.add(sub);
                }
            }
            return filterPrefix(allowed, args[0]);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!hasSubcommandPermission(permissionCheck, sub)) {
            return List.of();
        }

        return switch (sub) {
            case "remove", "info", "refresh", "play", "pause", "seek" ->
                args.length == 2 ? filterPrefix(screenIds(), args[1]) : List.of();
            case "source" -> completeSource(args);
            case "player" -> completePlayer(args);
            case "profile" -> completeProfile(args);
            default -> List.of();
        };
    }

    private void handleCreate(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_CREATE)) {
            actor.reply().send(messages.noPermission(PERM_CREATE));
            return;
        }
        if (!actor.isPlayer()) {
            actor.reply().send(messages.playerOnly());
            return;
        }
        if (args.length != 3) {
            actor.reply().send(messages.usage("/vd create <id> <columns>x<rows>"));
            return;
        }

        String id = args[1];
        if (!ScreenSpec.isValidId(id)) {
            actor.reply().send(messages.invalidId());
            return;
        }

        PluginSettings settings = settingsSupplier.get();
        ArgumentParsers.ScreenSize size =
                ArgumentParsers.parseSize(args[2], settings.maxScreenColumns(), settings.maxScreenRows());
        if (size == null) {
            actor.reply().send(messages.invalidSize(settings.maxScreenColumns() + "x" + settings.maxScreenRows()));
            return;
        }

        if (service.screen(id).isPresent()) {
            actor.reply().send(messages.screenAlreadyExists(id));
            return;
        }

        Optional<TargetPlacement> placementOpt = actor.targetPlacement().get();
        if (placementOpt.isEmpty()) {
            actor.reply().send(messages.noTargetBlock());
            return;
        }

        TargetPlacement placement = placementOpt.get();
        var geometry = new ScreenGeometry(
                placement.worldId(),
                placement.originX(),
                placement.originY(),
                placement.originZ(),
                placement.facing(),
                size.columns(),
                size.rows());
        ScreenSpec spec = ScreenSpec.builder(id, geometry)
                .viewDistance(settings.viewDistance())
                .updateDistance(settings.updateDistance())
                .build();

        Screen created;
        try {
            created = screenCreator.apply(spec);
        } catch (IllegalArgumentException invalid) {
            if (service.screen(id).isPresent()
                    || (invalid.getMessage() != null && invalid.getMessage().contains("already exists"))) {
                actor.reply().send(messages.screenAlreadyExists(id));
            } else {
                String reason = invalid.getMessage() != null ? invalid.getMessage() : "invalid screen parameters";
                actor.reply().send(messages.commandError(reason));
            }
            return;
        } catch (IllegalStateException limitOrCancelled) {
            actor.reply().send(messages.screenLimitReached());
            return;
        }

        storage.recordCreated(new PersistedScreen(
                created.id(),
                placement.worldName(),
                placement.originX(),
                placement.originY(),
                placement.originZ(),
                placement.facing(),
                size.columns(),
                size.rows(),
                null));

        actor.reply()
                .send(messages.screenCreated(
                        created.id(),
                        size.columns() + "x" + size.rows(),
                        placement.facing().name().toLowerCase(Locale.ROOT),
                        placement.originX(),
                        placement.originY(),
                        placement.originZ(),
                        placement.worldName()));
    }

    private void handleRemove(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_REMOVE)) {
            actor.reply().send(messages.noPermission(PERM_REMOVE));
            return;
        }
        if (args.length != 2) {
            actor.reply().send(messages.usage("/vd remove <id>"));
            return;
        }

        String id = args[1];
        Optional<Screen> screen = service.screen(id);
        if (screen.isEmpty()) {
            actor.reply().send(messages.screenNotFound(id));
            return;
        }

        String actualId = screen.get().id();
        screen.get().remove();
        storage.recordRemoved(actualId);
        actor.reply().send(messages.screenRemoved(actualId));
    }

    private void handleList(CommandActor actor, Messages messages) {
        if (!actor.hasPermission(PERM_LIST)) {
            actor.reply().send(messages.noPermission(PERM_LIST));
            return;
        }

        List<Screen> screens = List.copyOf(service.screens());
        if (screens.isEmpty()) {
            actor.reply().send(messages.screenListEmpty());
            return;
        }

        actor.reply().send(messages.screenListHeader(screens.size()));

        for (Screen screen : screens) {
            ScreenGeometry geometry = screen.geometry();
            String sourceDesc =
                    screen.source().map(VisionDisplayCommand::describeSource).orElse("none");
            actor.reply()
                    .send(messages.screenListEntry(
                            screen.id(),
                            geometry.columns() + "x" + geometry.rows(),
                            geometry.world().toString(),
                            sourceDesc));
        }
    }

    private void handleInfo(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_INFO)) {
            actor.reply().send(messages.noPermission(PERM_INFO));
            return;
        }
        if (args.length != 2) {
            actor.reply().send(messages.usage("/vd info <id>"));
            return;
        }

        Optional<Screen> screenOpt = service.screen(args[1]);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(args[1]));
            return;
        }

        Screen screen = screenOpt.get();
        ScreenGeometry geometry = screen.geometry();
        ScreenStats stats = screen.stats();
        String sourceDesc =
                screen.source().map(VisionDisplayCommand::describeInfoSource).orElse("none");
        String fps = String.format(Locale.ROOT, "%.1f", stats.framesPerSecond());

        Reply reply = actor.reply();
        reply.send(messages.screenInfoHeader(screen.id()));
        reply.send(messages.screenInfoGeometry(
                geometry.columns() + "x" + geometry.rows(),
                geometry.facing().name(),
                geometry.originX(),
                geometry.originY(),
                geometry.originZ(),
                geometry.world().toString()));
        reply.send(messages.screenInfoSource(sourceDesc));
        reply.send(messages.screenInfoViewers(stats.activeViewers(), stats.pausedViewers(), stats.contentGroups()));
        reply.send(messages.screenInfoStats(fps, stats.framesSent(), stats.framesDropped(), stats.bytesSent()));

        Playback playback = screen.playback();
        if (playback.state() != PlaybackState.STOPPED || !playback.duration().isZero()) {
            reply.send(messages.screenInfoPlayback(
                    playback.state().name(),
                    formatDuration(playback.position()),
                    formatDuration(playback.duration()),
                    playback.isLooping()));
        }
    }

    private void handleSource(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_SOURCE)) {
            actor.reply().send(messages.noPermission(PERM_SOURCE));
            return;
        }
        if (args.length < 4) {
            actor.reply().send(messages.usage("/vd source <id> <image <file>|url <url>|video <file>> [options]"));
            return;
        }

        String id = args[1];
        Optional<Screen> screenOpt = service.screen(id);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(id));
            return;
        }

        Screen screen = screenOpt.get();
        String type = args[2].toLowerCase(Locale.ROOT);

        if ("url".equals(type)) {
            handleUrlSource(actor, screen, args, messages);
            return;
        }
        if ("video".equals(type)) {
            handleVideoSource(actor, screen, args, messages);
            return;
        }
        if (!"image".equals(type)) {
            actor.reply().send(messages.sourceUnsupportedType(args[2]));
            return;
        }

        String fileArg = args[3];
        ArgumentParsers.ParsedOptions parsedOptions = ArgumentParsers.parseRenderOptions(args, 4);
        if (parsedOptions.options() == null) {
            actor.reply()
                    .send(messages.sourceInvalidOption(
                            parsedOptions.invalidToken() != null ? parsedOptions.invalidToken() : ""));
            return;
        }

        try {
            MediaPaths.validateRelativePath(fileArg);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused image path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(id),
                    LogSanitizer.sanitizeForLog(fileArg));
            actor.reply().send(messages.sourceFileRefused(refusalReason(refused)));
            return;
        }

        RenderOptions options = parsedOptions.options();

        ioExecutor.execute(() -> applyImageSourceOffThread(screen, fileArg, options, actor.reply()));
    }

    private void handleUrlSource(CommandActor actor, Screen screen, String[] args, Messages messages) {
        UrlTemplate template;
        try {
            template = UrlTemplate.parse(args[3]);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused URL source for screen {0}",
                    LogSanitizer.sanitizeForLog(screen.id()));
            actor.reply().send(messages.sourceUrlRefused(refusalReason(refused)));
            return;
        }

        ArgumentParsers.ParsedUrlOptions parsed = ArgumentParsers.parseUrlOptions(args, 4);
        if (parsed.options() == null || parsed.refresh() == null) {
            actor.reply()
                    .send(messages.sourceInvalidOption(parsed.invalidToken() != null ? parsed.invalidToken() : ""));
            return;
        }

        Duration refresh = parsed.refresh();
        UrlSource urlSource = ContentSource.url(template, refresh, parsed.options());
        screen.setSource(urlSource);
        storage.recordSourceUpdated(screen.id(), PersistedSource.url(urlSource));
        actor.reply().send(messages.sourceSetUrl(screen.id(), template.redacted()));
    }

    private void handleVideoSource(CommandActor actor, Screen screen, String[] args, Messages messages) {
        String fileArg = args[3];
        ArgumentParsers.ParsedVideoOptions parsedOptions = ArgumentParsers.parseVideoOptions(args, 4);
        if (parsedOptions.invalidToken() != null) {
            actor.reply().send(messages.sourceInvalidOption(parsedOptions.invalidToken()));
            return;
        }

        try {
            MediaPaths.validateRelativePath(fileArg);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused video path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            actor.reply().send(messages.sourceFileRefused(refusalReason(refused)));
            return;
        }

        Boolean looping = parsedOptions.looping();
        ioExecutor.execute(() -> applyVideoSourceOffThread(screen, fileArg, looping, actor.reply()));
    }

    private void applyVideoSourceOffThread(Screen screen, String fileArg, @Nullable Boolean looping, Reply reply) {
        Messages messages = messagesSupplier.get();

        try {
            Path confined = MediaPaths.confine(mediaRoot, fileArg);
            screen.setSource(ContentSource.video(confined));
            if (looping != null) {
                screen.playback().setLooping(looping);
            }
            storage.recordSourceUpdated(screen.id(), PersistedSource.video(fileArg, looping));
            reply.send(messages.sourceSetVideo(screen.id(), fileArg));
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused video path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            reply.send(messages.sourceFileRefused(refusalReason(refused)));
        } catch (RuntimeException failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Failed to apply video source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                    failure);
            reply.send(messages.commandError("could not set video source"));
        }
    }

    private void applyImageSourceOffThread(Screen screen, String fileArg, RenderOptions options, Reply reply) {
        Messages messages = messagesSupplier.get();

        try {
            Path confined = MediaPaths.confine(mediaRoot, fileArg);
            screen.setSource(ContentSource.image(confined, options));
            storage.recordSourceUpdated(screen.id(), PersistedSource.image(fileArg, options));
            reply.send(messages.sourceSetImage(screen.id(), fileArg));
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused image path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            reply.send(messages.sourceFileRefused(refusalReason(refused)));
        } catch (RuntimeException failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Failed to apply image source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                    failure);
            reply.send(messages.commandError("could not set image source"));
        }
    }

    private void handlePlayer(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_PLAYER)) {
            actor.reply().send(messages.noPermission(PERM_PLAYER));
            return;
        }
        if (args.length < 4) {
            actor.reply()
                    .send(messages.usage(
                            "/vd player <id> <player> <set <image <file>|url <url>|video <file>> [options]|clear>"));
            return;
        }

        String id = args[1];
        Optional<Screen> screenOpt = service.screen(id);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(id));
            return;
        }

        String playerArg = args[2];
        Optional<UUID> targetPlayerOpt = playerResolver.apply(playerArg);
        if (targetPlayerOpt.isEmpty()) {
            actor.reply().send(messages.playerNotFound(playerArg));
            return;
        }

        Screen screen = screenOpt.get();
        UUID targetPlayer = targetPlayerOpt.get();
        String action = args[3].toLowerCase(Locale.ROOT);

        if ("clear".equals(action) || "reset".equals(action)) {
            if (args.length != 4) {
                actor.reply().send(messages.usage("/vd player <id> <player> clear"));
                return;
            }

            screen.clearSource(targetPlayer);
            actor.reply().send(messages.playerSourceCleared(screen.id(), playerArg));
            return;
        }

        if (!"set".equals(action)) {
            actor.reply()
                    .send(messages.usage(
                            "/vd player <id> <player> <set <image <file>|url <url>|video <file>> [options]|clear>"));
            return;
        }

        if (args.length < 6) {
            actor.reply()
                    .send(messages.usage("/vd player <id> <player> set <image <file>|url <url>|video <file>>"
                            + " [refresh=...] [fit=...] [dither=...] [alpha=...]"));
            return;
        }

        String type = args[4].toLowerCase(Locale.ROOT);
        if ("url".equals(type)) {
            handlePlayerUrlSource(actor, screen, targetPlayer, playerArg, args, messages);
            return;
        }
        if ("video".equals(type)) {
            handlePlayerVideoSource(actor, screen, targetPlayer, playerArg, args, messages);
            return;
        }
        if (!"image".equals(type)) {
            actor.reply().send(messages.sourceUnsupportedType(args[4]));
            return;
        }

        String fileArg = args[5];
        ArgumentParsers.ParsedOptions parsedOptions = ArgumentParsers.parseRenderOptions(args, 6);
        if (parsedOptions.options() == null) {
            actor.reply()
                    .send(messages.sourceInvalidOption(
                            parsedOptions.invalidToken() != null ? parsedOptions.invalidToken() : ""));
            return;
        }

        try {
            MediaPaths.validateRelativePath(fileArg);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused per-player image path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(id),
                    LogSanitizer.sanitizeForLog(fileArg));
            actor.reply().send(messages.sourceFileRefused(refusalReason(refused)));
            return;
        }

        RenderOptions options = parsedOptions.options();

        ioExecutor.execute(() ->
                applyPlayerImageSourceOffThread(screen, targetPlayer, playerArg, fileArg, options, actor.reply()));
    }

    private void applyPlayerImageSourceOffThread(
            Screen screen, UUID targetPlayer, String playerArg, String fileArg, RenderOptions options, Reply reply) {
        Messages messages = messagesSupplier.get();

        try {
            Path confined = MediaPaths.confine(mediaRoot, fileArg);
            screen.setSource(targetPlayer, ContentSource.image(confined, options));
            reply.send(messages.playerSourceSetImage(screen.id(), playerArg, fileArg));
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused per-player image path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            reply.send(messages.sourceFileRefused(refusalReason(refused)));
        } catch (RuntimeException failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Failed to apply per-player image source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                    failure);
            reply.send(messages.commandError("could not set per-player image source"));
        }
    }

    private void handlePlayerUrlSource(
            CommandActor actor, Screen screen, UUID targetPlayer, String playerArg, String[] args, Messages messages) {
        UrlTemplate template;
        try {
            template = UrlTemplate.parse(args[5]);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused per-player URL source for screen {0}",
                    LogSanitizer.sanitizeForLog(screen.id()));
            actor.reply().send(messages.sourceUrlRefused(refusalReason(refused)));
            return;
        }

        ArgumentParsers.ParsedUrlOptions parsedOptions = ArgumentParsers.parseUrlOptions(args, 6);
        if (parsedOptions.options() == null || parsedOptions.refresh() == null) {
            actor.reply()
                    .send(messages.sourceInvalidOption(
                            parsedOptions.invalidToken() != null ? parsedOptions.invalidToken() : ""));
            return;
        }

        screen.setSource(targetPlayer, ContentSource.url(template, parsedOptions.refresh(), parsedOptions.options()));
        actor.reply().send(messages.playerSourceSetUrl(screen.id(), playerArg, template.redacted()));
    }

    private void handlePlayerVideoSource(
            CommandActor actor, Screen screen, UUID targetPlayer, String playerArg, String[] args, Messages messages) {
        if (args.length != 6) {
            actor.reply().send(messages.usage("/vd player <id> <player> set video <file>"));
            return;
        }

        String fileArg = args[5];
        try {
            MediaPaths.validateRelativePath(fileArg);
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused per-player video path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            actor.reply().send(messages.sourceFileRefused(refusalReason(refused)));
            return;
        }

        ioExecutor.execute(
                () -> applyPlayerVideoSourceOffThread(screen, targetPlayer, playerArg, fileArg, actor.reply()));
    }

    private void applyPlayerVideoSourceOffThread(
            Screen screen, UUID targetPlayer, String playerArg, String fileArg, Reply reply) {
        Messages messages = messagesSupplier.get();

        try {
            Path confined = MediaPaths.confine(mediaRoot, fileArg);
            screen.setSource(targetPlayer, ContentSource.video(confined));
            reply.send(messages.playerSourceSetVideo(screen.id(), playerArg, fileArg));
        } catch (SourceRefusedException refused) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Refused per-player video path for screen {0}: {1}",
                    LogSanitizer.sanitizeForLog(screen.id()),
                    LogSanitizer.sanitizeForLog(fileArg));
            reply.send(messages.sourceFileRefused(refusalReason(refused)));
        } catch (RuntimeException failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Failed to apply per-player video source for screen " + LogSanitizer.sanitizeForLog(screen.id()),
                    failure);
            reply.send(messages.commandError("could not set per-player video source"));
        }
    }

    private void handlePlay(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_PLAY)) {
            actor.reply().send(messages.noPermission(PERM_PLAY));
            return;
        }
        if (args.length != 2) {
            actor.reply().send(messages.usage("/vd play <id>"));
            return;
        }

        Optional<Screen> screenOpt = service.screen(args[1]);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(args[1]));
            return;
        }

        Screen screen = screenOpt.get();
        screen.playback().play();
        actor.reply().send(messages.playbackPlayed(screen.id()));
    }

    private void handlePause(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_PAUSE)) {
            actor.reply().send(messages.noPermission(PERM_PAUSE));
            return;
        }
        if (args.length != 2) {
            actor.reply().send(messages.usage("/vd pause <id>"));
            return;
        }

        Optional<Screen> screenOpt = service.screen(args[1]);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(args[1]));
            return;
        }

        Screen screen = screenOpt.get();
        screen.playback().pause();
        actor.reply().send(messages.playbackPaused(screen.id()));
    }

    private void handleSeek(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_SEEK)) {
            actor.reply().send(messages.noPermission(PERM_SEEK));
            return;
        }
        if (args.length != 3) {
            actor.reply().send(messages.usage("/vd seek <id> <time>"));
            return;
        }

        Optional<Screen> screenOpt = service.screen(args[1]);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(args[1]));
            return;
        }

        Duration target = ArgumentParsers.parseSeekTime(args[2]);
        if (target == null) {
            actor.reply().send(messages.playbackInvalidTime(args[2]));
            return;
        }

        Screen screen = screenOpt.get();
        screen.playback().seek(target);
        actor.reply().send(messages.playbackSeeked(screen.id(), args[2]));
    }

    private void handleRefresh(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_REFRESH)) {
            actor.reply().send(messages.noPermission(PERM_REFRESH));
            return;
        }
        if (args.length != 2) {
            actor.reply().send(messages.usage("/vd refresh <id>"));
            return;
        }

        String id = args[1];
        Optional<Screen> screenOpt = service.screen(id);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(id));
            return;
        }

        Screen screen = screenOpt.get();
        Reply reply = actor.reply();
        reply.send(messages.refreshStarted(screen.id()));

        CompletableFuture<Void> ignored = screen.refresh().whenComplete((unused, failure) -> {
            Messages current = messagesSupplier.get();
            if (failure == null) {
                reply.send(current.refreshSuccess(screen.id()));
            } else {
                reply.send(current.refreshFailed(screen.id(), refreshFailureReason(failure)));
            }
        });
    }

    private void handleProfile(CommandActor actor, String[] args, Messages messages) {
        if (!actor.hasPermission(PERM_PROFILE)) {
            actor.reply().send(messages.noPermission(PERM_PROFILE));
            return;
        }
        if (args.length < 2 || args.length > 3) {
            actor.reply().send(messages.usage("/vd profile <id> [duration]"));
            return;
        }

        Optional<Screen> screenOpt = service.screen(args[1]);
        if (screenOpt.isEmpty()) {
            actor.reply().send(messages.screenNotFound(args[1]));
            return;
        }

        Duration duration = DEFAULT_PROFILE_DURATION;
        if (args.length == 3) {
            Duration parsed = ArgumentParsers.parseDuration(args[2]);
            if (parsed == null
                    || parsed.compareTo(MIN_PROFILE_DURATION) < 0
                    || parsed.compareTo(MAX_PROFILE_DURATION) > 0) {
                actor.reply().send(messages.commandError("profile duration must be between 1s and 60s"));
                return;
            }
            duration = parsed;
        }

        Screen screen = screenOpt.get();
        Reply reply = actor.reply();
        CompletableFuture<ProfileReport> future = screenProfiler.apply(screen.id(), duration);

        if (future.isCompletedExceptionally()) {
            CompletableFuture<ProfileReport> ignored = future.whenComplete((report, failure) ->
                    reply.send(messagesSupplier.get().commandError(profileFailureReason(failure))));
            return;
        }

        reply.send(messages.profileStarted(screen.id(), ProfileReport.formatDuration(duration)));

        CompletableFuture<ProfileReport> ignored = future.whenComplete((report, failure) -> {
            Messages current = messagesSupplier.get();
            if (failure != null) {
                reply.send(current.commandError(profileFailureReason(failure)));
                return;
            }

            sendProfileReport(reply, current, report);
        });
    }

    private static void sendProfileReport(Reply reply, Messages messages, ProfileReport report) {
        double heapStartMiB = ProfileReport.toMiB(report.heapStartBytes());
        double heapEndMiB = ProfileReport.toMiB(report.heapEndBytes());
        double heapDeltaMiB = heapEndMiB - heapStartMiB;

        reply.send(messages.profileHeader(report.screenId(), ProfileReport.formatDuration(report.duration())));
        reply.send(messages.profileViewers(report.activeViewers(), report.pausedViewers(), report.contentGroups()));
        reply.send(messages.profileThroughput(
                String.format(Locale.ROOT, "%.1f", report.framesPerSecond()),
                report.framesSent(),
                report.framesDropped(),
                report.underruns(),
                ProfileReport.formatRate(report.bytesPerSecond()),
                ProfileReport.formatRate(report.bytesPerViewerPerSecond())));
        reply.send(messages.profileTurns(
                String.format(Locale.ROOT, "%.2f", ProfileReport.toMillis(report.turnMedianNanos())),
                String.format(Locale.ROOT, "%.2f", ProfileReport.toMillis(report.turnP99Nanos())),
                report.turnSampleCount()));
        reply.send(messages.profileCpu(
                ProfileReport.formatCpu(report.broadcastCpuPercent()),
                ProfileReport.formatCpu(report.videoCpuPercent()),
                ProfileReport.formatCpu(report.mediaCpuPercent()),
                ProfileReport.formatCpu(report.nettyCpuPercent())));
        reply.send(messages.profileHeap(
                String.format(Locale.ROOT, "%.1f", heapStartMiB),
                String.format(Locale.ROOT, "%.1f", heapEndMiB),
                String.format(Locale.ROOT, "%+.1f", heapDeltaMiB)));
        reply.send(messages.profileSummary(report.compactSummary()));
    }

    private List<String> completeProfile(String[] args) {
        if (args.length == 2) {
            return filterPrefix(screenIds(), args[1]);
        }
        if (args.length == 3) {
            return filterPrefix(PROFILE_DURATION_SUGGESTIONS, args[2]);
        }

        return List.of();
    }

    private static String profileFailureReason(Throwable failure) {
        Throwable unwrapped =
                failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;

        if ((unwrapped instanceof IllegalStateException
                        || unwrapped instanceof IllegalArgumentException
                        || unwrapped instanceof VisionDisplayException)
                && unwrapped.getMessage() != null) {
            return unwrapped.getMessage();
        }

        return "profile aborted";
    }

    private void handleReload(CommandActor actor, Messages messages) {
        if (!actor.hasPermission(PERM_RELOAD)) {
            actor.reply().send(messages.noPermission(PERM_RELOAD));
            return;
        }

        actor.reply().send(messages.reloadStarted());
        reloadAction.accept(actor.reply());
    }

    private List<String> completeSource(String[] args) {
        if (args.length == 2) {
            return filterPrefix(screenIds(), args[1]);
        }
        if (args.length == 3) {
            return filterPrefix(SOURCE_TYPES, args[2]);
        }
        if (args.length == 4 && ("image".equalsIgnoreCase(args[2]) || "video".equalsIgnoreCase(args[2]))) {
            return filterPrefix(mediaIndex.entries(), args[3]);
        }
        if (args.length >= 5 && "image".equalsIgnoreCase(args[2])) {
            return filterPrefix(OPTION_SUGGESTIONS, args[args.length - 1]);
        }
        if (args.length >= 5 && "url".equalsIgnoreCase(args[2])) {
            return filterPrefix(URL_OPTION_SUGGESTIONS, args[args.length - 1]);
        }
        if (args.length == 5 && "video".equalsIgnoreCase(args[2])) {
            return filterPrefix(VIDEO_OPTION_SUGGESTIONS, args[4]);
        }

        return List.of();
    }

    private List<String> completePlayer(String[] args) {
        if (args.length == 2) {
            return filterPrefix(screenIds(), args[1]);
        }
        if (args.length == 3) {
            return filterPrefix(onlinePlayerNames.get(), args[2]);
        }
        if (args.length == 4) {
            return filterPrefix(PLAYER_ACTIONS, args[3]);
        }
        if (args.length == 5 && "set".equalsIgnoreCase(args[3])) {
            return filterPrefix(SOURCE_TYPES, args[4]);
        }
        if (args.length == 6
                && "set".equalsIgnoreCase(args[3])
                && ("image".equalsIgnoreCase(args[4]) || "video".equalsIgnoreCase(args[4]))) {
            return filterPrefix(mediaIndex.entries(), args[5]);
        }
        if (args.length >= 7 && "set".equalsIgnoreCase(args[3]) && "image".equalsIgnoreCase(args[4])) {
            return filterPrefix(OPTION_SUGGESTIONS, args[args.length - 1]);
        }
        if (args.length >= 7 && "set".equalsIgnoreCase(args[3]) && "url".equalsIgnoreCase(args[4])) {
            return filterPrefix(URL_OPTION_SUGGESTIONS, args[args.length - 1]);
        }

        return List.of();
    }

    private List<String> screenIds() {
        List<String> ids = new ArrayList<>();

        for (Screen screen : service.screens()) {
            ids.add(screen.id());
        }

        return ids;
    }

    private static boolean hasSubcommandPermission(Predicate<String> permissionCheck, String subcommand) {
        String permission = switch (subcommand) {
            case "create" -> PERM_CREATE;
            case "remove" -> PERM_REMOVE;
            case "list" -> PERM_LIST;
            case "info" -> PERM_INFO;
            case "source" -> PERM_SOURCE;
            case "player" -> PERM_PLAYER;
            case "refresh" -> PERM_REFRESH;
            case "play" -> PERM_PLAY;
            case "pause" -> PERM_PAUSE;
            case "seek" -> PERM_SEEK;
            case "profile" -> PERM_PROFILE;
            case "reload" -> PERM_RELOAD;
            default -> "";
        };

        return !permission.isEmpty() && (permissionCheck.test(permission) || permissionCheck.test(ADMIN_PERMISSION));
    }

    private static List<String> filterPrefix(List<String> candidates, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();

        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(candidate);
            }
        }

        return List.copyOf(matches);
    }

    private static Optional<TargetPlacement> rayTracePlacement(Player player) {
        RayTraceResult hit = player.rayTraceBlocks(TARGET_RANGE_BLOCKS);
        if (hit == null) {
            return Optional.empty();
        }

        Block block = hit.getHitBlock();
        BlockFace face = hit.getHitBlockFace();
        if (block == null || face == null) {
            return Optional.empty();
        }

        ScreenFacing facing = ArgumentParsers.toScreenFacing(face);
        if (facing == null) {
            return Optional.empty();
        }

        Block origin = block.getRelative(face);

        return Optional.of(new TargetPlacement(
                origin.getWorld().getUID(),
                origin.getWorld().getName(),
                origin.getX(),
                origin.getY(),
                origin.getZ(),
                facing));
    }

    private static String describeSource(ContentSource source) {
        return switch (source) {
            case ImageSource image -> {
                Path fileName = image.file().getFileName();
                yield "image " + (fileName != null ? fileName : "file");
            }
            case UrlSource url -> "url " + url.template().host();
            case VideoSource video -> {
                Path fileName = video.file().getFileName();
                yield "video " + (fileName != null ? fileName : "file");
            }
            case CustomSource ignored -> "custom";
        };
    }

    private static String describeInfoSource(ContentSource source) {
        return switch (source) {
            case ImageSource image -> {
                Path fileName = image.file().getFileName();
                yield "image " + (fileName != null ? fileName : "file");
            }
            case UrlSource url -> "url " + url.template().redacted();
            case VideoSource video -> {
                Path fileName = video.file().getFileName();
                yield "video " + (fileName != null ? fileName : "file");
            }
            case CustomSource ignored -> "custom";
        };
    }

    private static String formatDuration(Duration duration) {
        long totalSeconds = Math.max(0L, duration.toSeconds());
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;

        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    private static String refusalReason(SourceRefusedException refused) {
        String message = refused.getMessage();

        return message != null ? message : "source refused";
    }

    private static String refreshFailureReason(Throwable failure) {
        Throwable unwrapped =
                failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;

        if (unwrapped instanceof VisionDisplayException vdException && vdException.getMessage() != null) {
            return vdException.getMessage();
        }

        return "source unreachable";
    }
}
