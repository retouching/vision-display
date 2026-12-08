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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.ImageSource;
import party.maigo.visiondisplay.api.source.VideoSource;
import party.maigo.visiondisplay.plugin.message.Messages;
import party.maigo.visiondisplay.plugin.message.MessagesLoader;
import party.maigo.visiondisplay.plugin.message.Reply;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;
import party.maigo.visiondisplay.plugin.storage.MediaFileIndex;
import party.maigo.visiondisplay.plugin.storage.ScreenStorage;

final class VisionDisplayCommandTest {
    @ParameterizedTest
    @CsvSource({
        "create, visiondisplay.command.create",
        "remove, visiondisplay.command.remove",
        "list, visiondisplay.command.list",
        "info, visiondisplay.command.info",
        "source, visiondisplay.command.source",
        "player, visiondisplay.command.player",
        "play, visiondisplay.command.play",
        "pause, visiondisplay.command.pause",
        "seek, visiondisplay.command.seek",
        "profile, visiondisplay.command.profile",
        "reload, visiondisplay.command.reload"
    })
    void refusesEverySubcommandWithoutPermissionAndHidesTabCompletions(
            String subcommand, String expectedPermission, @TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        var actor = CommandActor.console(Set.of()::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {subcommand});

        assertThat(sent).anyMatch(line -> line.contains(expectedPermission));
        assertThat(harness.command.tabComplete(Set.of()::contains, new String[] {""}))
                .isEmpty();
        assertThat(harness.command.tabComplete(Set.of()::contains, new String[] {subcommand, ""}))
                .isEmpty();
    }

    @Test
    void refusesCreateFromConsole(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        var actor = CommandActor.console(Set.of("visiondisplay.command.create")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "hall", "4x3"});

        assertThat(sent).anyMatch(line -> line.contains("requires a player"));
        assertThat(harness.service.screens()).isEmpty();
    }

    @Test
    void createsListsSetsImageSourceAndRemovesScreen(@TempDir Path tempDir) throws IOException {
        var harness = new CommandHarness(tempDir);
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        Path image = Files.writeString(mediaRoot.resolve("banner.png"), "png");
        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 10, 70, -5, ScreenFacing.NORTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "hall", "4x3"});
        assertThat(harness.service.screen("hall")).isPresent();

        harness.command.execute(actor, new String[] {"list"});
        assertThat(sent).anyMatch(line -> line.contains("hall") && line.contains("4x3"));

        harness.command.execute(
                actor, new String[] {"source", "hall", "image", "banner.png", "fit=fill", "dither=none"});
        Optional<ContentSource> source =
                harness.service.screen("hall").orElseThrow().source();
        assertThat(source).isPresent();
        assertThat(source.orElseThrow()).isInstanceOf(ImageSource.class);
        assertThat(((ImageSource) source.orElseThrow()).file()).isEqualTo(image.toRealPath());

        harness.command.execute(actor, new String[] {"remove", "hall"});
        assertThat(harness.service.screen("hall")).isEmpty();
    }

    @Test
    void showsScreenInfoWithRedactedUrlStatsAndPlayback(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 10, 70, -5, ScreenFacing.NORTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "lobby", "4x3"});
        FakeScreen screen = (FakeScreen) harness.service.screen("lobby").orElseThrow();
        screen.setSource(ContentSource.url(
                party.maigo.visiondisplay.api.source.UrlTemplate.parse(
                        "https://cdn.example.com/live.png?token=TOP_SECRET_123"),
                Duration.ofSeconds(30),
                party.maigo.visiondisplay.api.source.RenderOptions.defaults()));
        screen.setStats(ScreenStats.builder()
                .activeViewers(3)
                .pausedViewers(1)
                .contentGroups(2)
                .framesSent(120L)
                .bytesSent(262_144L)
                .framesDropped(4L)
                .framesPerSecond(19.5)
                .build());
        screen.playback().play();
        screen.playback().seek(Duration.ofSeconds(12));
        screen.playback().setLooping(true);
        sent.clear();

        harness.command.execute(actor, new String[] {"info", "lobby"});

        String output = String.join("\n", sent);
        assertThat(output).contains("lobby");
        assertThat(output).contains("4x3");
        assertThat(output).contains("NORTH");
        assertThat(output).contains("https://cdn.example.com/live.png");
        assertThat(output).doesNotContain("TOP_SECRET_123");
        assertThat(output).contains("3");
        assertThat(output).contains("1");
        assertThat(output).contains("2");
        assertThat(output).contains("120");
        assertThat(output).contains("4");
        assertThat(output).contains("19.5");
        assertThat(output).contains("PLAYING");

        sent.clear();
        harness.command.execute(actor, new String[] {"info", "missing"});
        assertThat(sent).anyMatch(line -> line.contains("missing") && line.contains("not found"));

        assertThat(harness.command.tabComplete(
                        Set.of("visiondisplay.command.info")::contains, new String[] {"info", "lo"}))
                .containsExactly("lobby");
    }

    @Test
    void refusesInvalidIdOversizedScreenAndPathTraversal(@TempDir Path tempDir) throws IOException {
        var harness = new CommandHarness(tempDir);
        Files.createDirectory(tempDir.resolve("media"));
        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 0, 64, 0, ScreenFacing.SOUTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "bad id!", "2x2"});
        assertThat(sent).anyMatch(line -> line.contains("Invalid screen id"));

        sent.clear();
        harness.command.execute(actor, new String[] {"create", "huge", "17x9"});
        assertThat(sent).anyMatch(line -> line.contains("Invalid size"));

        harness.command.execute(actor, new String[] {"create", "ok", "2x2"});
        sent.clear();
        harness.command.execute(actor, new String[] {"source", "ok", "image", "../secret.png"});
        assertThat(sent).anyMatch(line -> line.contains("refused"));
        assertThat(sent).noneMatch(line -> line.contains(tempDir.toString()));
        assertThat(harness.service.screen("ok").orElseThrow().source()).isEmpty();
    }

    @Test
    void invokesReloadActionWhenPermitted(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        var actor = CommandActor.console(Set.of("visiondisplay.command.reload")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"reload"});

        assertThat(harness.reloaded.get()).isTrue();
    }

    @Test
    void setsAndClearsPerPlayerImageSourceWithoutPersistingToStorage(@TempDir Path tempDir) throws IOException {
        var harness = new CommandHarness(tempDir);
        Path mediaRoot = Files.createDirectory(tempDir.resolve("media"));
        Path globalImg = Files.writeString(mediaRoot.resolve("global.png"), "png");
        Path vipImg = Files.writeString(mediaRoot.resolve("vip.png"), "png");
        UUID aliceId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        harness.players.put("Alice", aliceId);

        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 10, 70, -5, ScreenFacing.NORTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "hall", "4x3"});
        harness.command.execute(actor, new String[] {"source", "hall", "image", "global.png"});
        harness.command.execute(
                actor, new String[] {"player", "hall", "Alice", "set", "image", "vip.png", "fit=fill", "dither=none"});

        Screen screen = harness.service.screen("hall").orElseThrow();
        assertThat(screen.source()).isPresent();
        assertThat(((ImageSource) screen.source().orElseThrow()).file()).isEqualTo(globalImg.toRealPath());
        assertThat(screen.source(aliceId)).isPresent();
        assertThat(((ImageSource) screen.source(aliceId).orElseThrow()).file()).isEqualTo(vipImg.toRealPath());
        assertThat(sent).anyMatch(line -> line.contains("Alice") && line.contains("vip.png"));

        String screensYaml = Files.readString(tempDir.resolve("screens.yml"));
        assertThat(screensYaml).doesNotContain("vip.png");
        assertThat(screensYaml).doesNotContain("Alice");

        sent.clear();
        harness.command.execute(actor, new String[] {"player", "hall", "Alice", "clear"});

        assertThat(((ImageSource) screen.source(aliceId).orElseThrow()).file()).isEqualTo(globalImg.toRealPath());
        assertThat(sent).anyMatch(line -> line.contains("cleared") && line.contains("Alice"));
    }

    @Test
    void refusesUnknownPlayerAndPathTraversalOnPlayerSubcommand(@TempDir Path tempDir) throws IOException {
        var harness = new CommandHarness(tempDir);
        Files.createDirectory(tempDir.resolve("media"));
        UUID aliceId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        harness.players.put("Alice", aliceId);

        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 0, 64, 0, ScreenFacing.SOUTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "hall", "2x2"});

        sent.clear();
        harness.command.execute(actor, new String[] {"player", "hall", "Ghost", "set", "image", "a.png"});
        assertThat(sent).anyMatch(line -> line.contains("Player Ghost not found"));

        sent.clear();
        harness.command.execute(actor, new String[] {"player", "hall", "Alice", "set", "image", "../secret.png"});
        assertThat(sent).anyMatch(line -> line.contains("refused"));
        assertThat(sent).noneMatch(line -> line.contains(tempDir.toString()));
        assertThat(harness.service.screen("hall").orElseThrow().source(aliceId)).isEmpty();
    }

    @Test
    void completesPlayerSubcommandArguments(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        UUID aliceId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        harness.players.put("Alice", aliceId);
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 0, 64, 0, ScreenFacing.SOUTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(ignored -> {}));
        harness.command.execute(actor, new String[] {"create", "hall", "2x2"});

        Set<String> perms = Set.of("visiondisplay.command.player");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"pl"}))
                .containsExactly("player");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"player", "h"}))
                .containsExactly("hall");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"player", "hall", "al"}))
                .containsExactly("Alice");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"player", "hall", "Alice", ""}))
                .containsExactly("set", "clear");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"player", "hall", "Alice", "set", ""}))
                .containsExactly("image", "url", "video");
        assertThat(harness.command.tabComplete(
                        perms::contains, new String[] {"player", "hall", "Alice", "set", "image", "a.png", "fit="}))
                .contains("fit=fit", "fit=fill", "fit=stretch");
    }

    @Test
    void setsUrlSourceRedactsQueryAndRefreshesScreen(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        UUID aliceId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
        harness.players.put("Alice", aliceId);

        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 0, 64, 0, ScreenFacing.SOUTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        harness.command.execute(actor, new String[] {"create", "hall", "2x2"});

        sent.clear();
        harness.command.execute(actor, new String[] {
            "source",
            "hall",
            "url",
            "https://cdn.example.com/banner.png?token=topsecret",
            "refresh=30s",
            "fit=fill",
            "dither=bayer"
        });

        Screen screen = harness.service.screen("hall").orElseThrow();
        assertThat(screen.source()).isPresent();
        assertThat(sent).anyMatch(line -> line.contains("https://cdn.example.com/banner.png"));
        assertThat(sent).noneMatch(line -> line.contains("topsecret"));

        sent.clear();
        harness.command.execute(actor, new String[] {
            "player",
            "hall",
            "Alice",
            "set",
            "url",
            "https://cdn.example.com/skin/{name}.png?key=secret2",
            "refresh=10s"
        });
        assertThat(screen.source(aliceId)).isPresent();
        assertThat(screen.source(aliceId).orElseThrow().toString()).contains("https://cdn.example.com/skin/{name}.png");
        assertThat(sent).anyMatch(line -> line.contains("https://cdn.example.com/skin/{name}.png"));
        assertThat(sent).noneMatch(line -> line.contains("secret2"));

        sent.clear();
        harness.command.execute(actor, new String[] {"refresh", "hall"});
        assertThat(sent).anyMatch(line -> line.contains("refreshed"));

        List<String> denied = new ArrayList<>();
        var noPermActor = CommandActor.console(perm -> false, new Reply(denied::add));
        harness.command.execute(noPermActor, new String[] {"refresh", "hall"});
        assertThat(denied).anyMatch(line -> line.contains("visiondisplay.command.refresh"));
    }

    @Test
    void distinguishesNonDuplicateIllegalArgumentFromDuplicateScreenIdOnCreate(@TempDir Path tempDir) {
        System.Logger logger = noopLogger();
        var service = new FakeScreenService();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
        Messages messages = MessagesLoader.defaults();
        var command = new VisionDisplayCommand(
                spec -> {
                    throw new IllegalArgumentException("screen size 4x4 exceeds limit 2x2");
                },
                service,
                storage,
                tempDir.resolve("media"),
                new MediaFileIndex(),
                PluginSettings::defaults,
                () -> messages,
                sender -> new Reply(ignored -> {}),
                Runnable::run,
                reply -> {},
                (id, duration) -> CompletableFuture.failedFuture(new IllegalStateException("unused")),
                name -> Optional.empty(),
                List::of,
                logger);

        List<String> sent = new ArrayList<>();
        var placement = new TargetPlacement(UUID.randomUUID(), "world", 0, 64, 0, ScreenFacing.SOUTH);
        var actor = CommandActor.player(
                UUID.randomUUID(),
                Set.of("visiondisplay.admin")::contains,
                () -> Optional.of(placement),
                new Reply(sent::add));

        command.execute(actor, new String[] {"create", "big", "4x4"});

        assertThat(sent).anyMatch(line -> line.contains("screen size 4x4 exceeds limit 2x2"));
        assertThat(sent).noneMatch(line -> line.contains("already exists"));
    }

    private static final class CommandHarness {
        private final FakeScreenService service = new FakeScreenService();
        private final Map<String, UUID> players = new LinkedHashMap<>();
        private final AtomicBoolean reloaded = new AtomicBoolean();
        private final AtomicReference<BiFunction<String, Duration, CompletableFuture<ProfileReport>>> profiler =
                new AtomicReference<>(
                        (id, duration) -> CompletableFuture.failedFuture(new IllegalStateException("not configured")));
        private final VisionDisplayCommand command;

        private CommandHarness(Path tempDir) {
            System.Logger logger = noopLogger();
            var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, logger);
            var mediaIndex = new MediaFileIndex();
            Messages messages = MessagesLoader.defaults();
            this.command = new VisionDisplayCommand(
                    service::createWithoutOwner,
                    service,
                    storage,
                    tempDir.resolve("media"),
                    mediaIndex,
                    PluginSettings::defaults,
                    () -> messages,
                    sender -> new Reply(ignored -> {}),
                    Runnable::run,
                    reply -> {
                        reloaded.set(true);
                        reply.send(messages.reloadSuccess());
                    },
                    (id, duration) -> profiler.get().apply(id, duration),
                    name -> Optional.ofNullable(players.get(name)),
                    () -> List.copyOf(players.keySet()),
                    logger);
        }
    }

    @Test
    void setsVideoSourceAndControlsPlaybackAndEnforcesPermissions(@TempDir Path tempDir) throws IOException {
        Path mediaRoot = tempDir.resolve("media");
        Files.createDirectories(mediaRoot);
        Files.write(mediaRoot.resolve("intro.vf"), new byte[] {'V', 'D', 'F', 0});

        var service = new FakeScreenService();
        var storage = new ScreenStorage(tempDir, PluginSettings::defaults, Runnable::run, noopLogger());
        var command = new VisionDisplayCommand(
                service::createWithoutOwner,
                service,
                storage,
                mediaRoot,
                new MediaFileIndex(),
                PluginSettings::defaults,
                MessagesLoader::defaults,
                sender -> new Reply(ignored -> {}),
                Runnable::run,
                ignored -> {},
                (id, duration) -> CompletableFuture.failedFuture(new IllegalStateException("unused")),
                name -> Optional.empty(),
                List::of,
                noopLogger());

        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 2, 2);
        Screen screen =
                service.createWithoutOwner(ScreenSpec.builder("stage", geometry).build());

        List<String> replies = new ArrayList<>();
        CommandActor admin = CommandActor.console(perm -> true, new Reply(replies::add));
        CommandActor unprivileged = CommandActor.console(perm -> false, new Reply(replies::add));

        command.execute(admin, new String[] {"source", "stage", "video", "intro.vf", "loop=true"});
        assertThat(screen.source()).isPresent();
        assertThat(screen.source().orElseThrow()).isInstanceOf(VideoSource.class);
        assertThat(screen.playback().isLooping()).isTrue();

        replies.clear();
        command.execute(admin, new String[] {"source", "stage", "video", "../secret.vf"});
        assertThat(replies).anyMatch(msg -> msg.contains("refused"));

        command.execute(admin, new String[] {"play", "stage"});
        assertThat(screen.playback().state()).isEqualTo(PlaybackState.PLAYING);

        command.execute(admin, new String[] {"pause", "stage"});
        assertThat(screen.playback().state()).isEqualTo(PlaybackState.PAUSED);

        command.execute(admin, new String[] {"seek", "stage", "1:30"});
        assertThat(screen.playback().position()).isEqualTo(Duration.ofSeconds(90));

        replies.clear();
        command.execute(unprivileged, new String[] {"play", "stage"});
        command.execute(unprivileged, new String[] {"pause", "stage"});
        command.execute(unprivileged, new String[] {"seek", "stage", "10s"});
        assertThat(replies).hasSize(3).allMatch(msg -> msg.contains("Permission"));
    }

    @Test
    void profilesScreenWithDefaultDurationAndPrintsReportWithUnderruns(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());

        var capturedDuration = new AtomicReference<@Nullable Duration>();
        var pending = new CompletableFuture<ProfileReport>();
        harness.profiler.set((id, duration) -> {
            capturedDuration.set(duration);
            return pending;
        });

        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "hall"});
        assertThat(capturedDuration.get()).isEqualTo(Duration.ofSeconds(15));
        assertThat(sent).anyMatch(line -> line.contains("Profiling screen hall") && line.contains("15s"));

        sent.clear();
        var report = new ProfileReport(
                "hall",
                Duration.ofSeconds(15),
                3,
                1,
                2,
                300L,
                4L,
                7L,
                450_000L,
                20.0,
                30_000.0,
                10_000.0,
                150,
                420_000L,
                980_000L,
                12.5,
                4.0,
                1.5,
                8.0,
                128L * 1024L * 1024L,
                144L * 1024L * 1024L);
        pending.complete(report);

        String output = String.join("\n", sent);
        assertThat(output).contains("hall");
        assertThat(output).contains("20.0");
        assertThat(output).contains("7 underruns");
        assertThat(output).contains("0.42");
        assertThat(output).contains("0.98");
        assertThat(output).contains("12.5%");
        assertThat(output).contains("8.0%");
        assertThat(output).contains("underruns=7");
        assertThat(output).contains(report.compactSummary());
    }

    @Test
    void profilesScreenWithExplicitMillisecondDuration(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());

        var capturedDuration = new AtomicReference<@Nullable Duration>();
        harness.profiler.set((id, duration) -> {
            capturedDuration.set(duration);
            return new CompletableFuture<>();
        });

        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "hall", "1500ms"});

        assertThat(capturedDuration.get()).isEqualTo(Duration.ofMillis(1500));
        assertThat(sent).anyMatch(line -> line.contains("Profiling screen hall") && line.contains("1.5s"));
    }

    @Test
    void refusesProfileWithWrongArity(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile"});
        harness.command.execute(actor, new String[] {"profile", "hall", "10s", "extra"});

        assertThat(sent).hasSize(2).allMatch(line -> line.contains("Usage: /vd profile <id> [duration]"));
    }

    @Test
    void refusesProfileWithInvalidOrOutOfBoundsDuration(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());

        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "hall", "0s"});
        harness.command.execute(actor, new String[] {"profile", "hall", "61s"});
        harness.command.execute(actor, new String[] {"profile", "hall", "bogus"});

        assertThat(sent).hasSize(3).allMatch(line -> line.contains("between 1s and 60s"));
    }

    @Test
    void refusesProfileForMissingScreen(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "missing", "10s"});

        assertThat(sent).anyMatch(line -> line.contains("missing") && line.contains("not found"));
    }

    @Test
    void reportsImmediateProfileFailureWithoutSendingStarted(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());
        harness.profiler.set((id, duration) -> CompletableFuture.failedFuture(
                new IllegalStateException("a profile is already running for screen " + id)));

        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "hall", "10s"});

        assertThat(sent).anyMatch(line -> line.contains("already running for screen hall"));
        assertThat(sent).noneMatch(line -> line.contains("Profiling screen hall"));
    }

    @Test
    void reportsAsyncProfileFailureAfterSendingStarted(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());

        var pending = new CompletableFuture<ProfileReport>();
        harness.profiler.set((id, duration) -> pending);

        List<String> sent = new ArrayList<>();
        CommandActor actor =
                CommandActor.console(Set.of("visiondisplay.command.profile")::contains, new Reply(sent::add));

        harness.command.execute(actor, new String[] {"profile", "hall", "10s"});
        assertThat(sent).anyMatch(line -> line.contains("Profiling screen hall") && line.contains("10s"));

        sent.clear();
        pending.completeExceptionally(new IllegalStateException("screen removed during profile: hall"));

        assertThat(sent)
                .anyMatch(line ->
                        line.contains("Command failed") && line.contains("screen removed during profile: hall"));
    }

    @Test
    void completesProfileSubcommandArguments(@TempDir Path tempDir) {
        var harness = new CommandHarness(tempDir);
        var geometry = new ScreenGeometry(UUID.randomUUID(), 0, 64, 0, ScreenFacing.NORTH, 4, 3);
        harness.service.createWithoutOwner(ScreenSpec.builder("hall", geometry).build());

        Set<String> perms = Set.of("visiondisplay.command.profile");

        assertThat(harness.command.tabComplete(perms::contains, new String[] {"pr"}))
                .containsExactly("profile");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"profile", "h"}))
                .containsExactly("hall");
        assertThat(harness.command.tabComplete(perms::contains, new String[] {"profile", "hall", ""}))
                .containsExactly("5s", "15s", "30s", "60s");
        assertThat(harness.command.tabComplete(Set.of()::contains, new String[] {"profile", "hall", ""}))
                .isEmpty();
    }

    private static final class FakeScreenService implements ScreenService {
        private final Map<String, FakeScreen> screens = new LinkedHashMap<>();

        Screen createWithoutOwner(ScreenSpec spec) {
            String key = spec.id().toLowerCase(Locale.ROOT);
            if (screens.containsKey(key)) {
                throw new IllegalArgumentException("screen already exists: " + spec.id());
            }

            var screen = new FakeScreen(spec.id(), spec.geometry(), () -> screens.remove(key));
            screens.put(key, screen);
            return screen;
        }

        @Override
        public Screen create(Plugin owner, ScreenSpec spec) {
            return createWithoutOwner(spec);
        }

        @Override
        public Optional<Screen> screen(String id) {
            return Optional.ofNullable(screens.get(id.toLowerCase(Locale.ROOT)));
        }

        @Override
        public Collection<Screen> screens() {
            return List.copyOf(screens.values());
        }

        @Override
        public MapPalette palette() {
            throw new UnsupportedOperationException("not used in command tests");
        }
    }

    private static final class FakeScreen implements Screen {
        private final String id;
        private final ScreenGeometry geometry;
        private final Runnable onRemove;
        private final Map<UUID, ContentSource> playerSources = new LinkedHashMap<>();
        private final FakePlayback playback = new FakePlayback();
        private @Nullable ContentSource source;
        private ScreenStats stats = ScreenStats.builder().build();

        private FakeScreen(String id, ScreenGeometry geometry, Runnable onRemove) {
            this.id = id;
            this.geometry = geometry;
            this.onRemove = onRemove;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Plugin owner() {
            throw new UnsupportedOperationException("not used in command tests");
        }

        @Override
        public ScreenGeometry geometry() {
            return geometry;
        }

        @Override
        public void setSource(ContentSource source) {
            this.source = source;
        }

        @Override
        public void setSource(UUID player, ContentSource source) {
            playerSources.put(player, source);
        }

        @Override
        public void clearSource(UUID player) {
            playerSources.remove(player);
        }

        @Override
        public Optional<ContentSource> source() {
            return Optional.ofNullable(source);
        }

        @Override
        public Optional<ContentSource> source(UUID player) {
            ContentSource override = playerSources.get(player);
            return override != null ? Optional.of(override) : source();
        }

        @Override
        public Playback playback() {
            return playback;
        }

        @Override
        public CompletableFuture<Void> refresh() {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public ScreenStats stats() {
            return stats;
        }

        private void setStats(ScreenStats stats) {
            this.stats = stats;
        }

        @Override
        public void remove() {
            onRemove.run();
        }
    }

    private static final class FakePlayback implements Playback {
        private PlaybackState state = PlaybackState.STOPPED;
        private Duration position = Duration.ZERO;
        private boolean looping;

        @Override
        public PlaybackState state() {
            return state;
        }

        @Override
        public Duration position() {
            return position;
        }

        @Override
        public Duration duration() {
            return Duration.ofSeconds(60);
        }

        @Override
        public boolean isLooping() {
            return looping;
        }

        @Override
        public void play() {
            state = PlaybackState.PLAYING;
        }

        @Override
        public void pause() {
            state = PlaybackState.PAUSED;
        }

        @Override
        public void seek(Duration position) {
            this.position = position;
        }

        @Override
        public void setLooping(boolean looping) {
            this.looping = looping;
        }
    }

    private static System.Logger noopLogger() {
        return new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return false;
            }

            @Override
            public void log(
                    Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {}

            @Override
            public void log(
                    Level level,
                    @Nullable ResourceBundle bundle,
                    @Nullable String format,
                    @Nullable Object @Nullable ... params) {}
        };
    }
}
