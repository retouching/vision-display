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

package party.maigo.visiondisplay.backend.bukkit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.event.Event;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.Screen;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.event.ScreenCreateEvent;
import party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.backend.bukkit.event.BukkitEvents;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTracker;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.provider.SourceResolver;
import party.maigo.visiondisplay.core.schedule.FakeTaskScheduler;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.core.transport.FakeTransport;

final class BukkitScreenServiceTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");

    private @Nullable Engine engine;

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.stop();
        }
    }

    @Test
    void createsLooksUpCaseInsensitivelyAndUsesNonContiguousEntityIds() {
        var cancelCreate = new AtomicBoolean();
        var cancelSource = new AtomicBoolean();
        var service = createService(
                event -> {
                    if (event instanceof ScreenCreateEvent create && cancelCreate.get()) {
                        create.setCancelled(true);
                    }
                    if (event instanceof ScreenSourceChangeEvent change && cancelSource.get()) {
                        change.setCancelled(true);
                    }
                },
                count -> new int[] {101, 205});
        Plugin owner = TestPlugins.enabled("DemoPlugin");
        var spec = ScreenSpec.builder("Lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 2, 1))
                .build();

        Screen created = service.create(owner, spec);

        assertThat(created.id()).isEqualTo("Lobby");
        assertThat(created.owner()).isSameAs(owner);
        assertThat(service.screen("lobby")).contains(created);
        assertThat(service.screens()).containsExactly(created);
        assertThat(service.palette()).isSameAs(CoreMapPalette.minecraft1_21());

        ScreenLayout layout =
                Objects.requireNonNull(engine).screenLayout("Lobby").orElseThrow();
        assertThat(layout.entityId(0)).isEqualTo(101);
        assertThat(layout.entityId(1)).isEqualTo(205);

        ContentSource image = ContentSource.image(Path.of("a.png"), RenderOptions.defaults());
        created.setSource(image);
        assertThat(created.source()).contains(image);

        ContentSource override = ContentSource.image(Path.of("b.png"), RenderOptions.defaults());
        created.setSource(PLAYER_ID, override);
        assertThat(created.source(PLAYER_ID)).contains(override);

        cancelSource.set(true);
        created.clearSource(PLAYER_ID);
        assertThat(created.source(PLAYER_ID)).contains(override);

        cancelSource.set(false);
        created.clearSource(PLAYER_ID);
        assertThat(created.source(PLAYER_ID)).contains(image);

        created.remove();
        created.remove();
        assertThat(service.screen("Lobby")).isEmpty();
        assertThatThrownBy(() -> created.setSource(image)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsDuplicateIdBeforeFiringCreateEventOrAllocatingEntityIds() {
        var createEvents = new AtomicInteger();
        var allocations = new AtomicInteger();
        var service = createService(
                event -> {
                    if (event instanceof ScreenCreateEvent) {
                        createEvents.incrementAndGet();
                    }
                },
                count -> {
                    allocations.incrementAndGet();
                    int[] ids = new int[count];
                    for (int i = 0; i < count; i++) {
                        ids[i] = 1000 + i;
                    }
                    return ids;
                });
        Plugin owner = TestPlugins.enabled("DemoPlugin");
        var spec = ScreenSpec.builder("Lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .build();

        service.create(owner, spec);

        assertThatThrownBy(() -> service.create(owner, spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already exists");
        assertThat(createEvents.get()).isEqualTo(1);
        assertThat(allocations.get()).isEqualTo(1);
    }

    @Test
    void tracksReloadCompletionAndPropagatesVisionDisplayExceptionFromRefresh() {
        var pendingResolve = new AtomicReference<CompletableFuture<FrameProvider>>();
        var service = createService(ignored -> {}, count -> new int[] {500});
        Objects.requireNonNull(engine).resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return true;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                CompletableFuture<FrameProvider> custom = pendingResolve.get();
                if (custom != null) {
                    return custom;
                }

                return CompletableFuture.completedFuture(new PushedFrameProvider() {
                    @Override
                    public void start(FrameReceiver receiver) {
                        receiver.submit(new IndexedFrame(
                                context.layout().columns(),
                                context.layout().rows(),
                                FrameFixtures.solid(context.layout().mapCount(), (byte) 4)));
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        Plugin owner = TestPlugins.enabled("DemoPlugin");
        var spec = ScreenSpec.builder("Refreshable", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .initialSource(ContentSource.image(Path.of("a.png"), RenderOptions.defaults()))
                .build();
        Screen screen = service.create(owner, spec);

        var reloadFuture = new CompletableFuture<FrameProvider>();
        pendingResolve.set(reloadFuture);

        CompletableFuture<Void> refreshed = screen.refresh();
        assertThat(refreshed).isNotDone();

        reloadFuture.completeExceptionally(new SourceLoadException("disk read failed"));

        assertThatThrownBy(() -> refreshed.get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(SourceLoadException.class)
                .hasMessageContaining("disk read failed");
    }

    @Test
    void completesRefreshFutureNormallyWhenReloadSucceeds() throws Exception {
        var pendingResolve = new AtomicReference<CompletableFuture<FrameProvider>>();
        var service = createService(ignored -> {}, count -> new int[] {600});
        Objects.requireNonNull(engine).resolvers().register(new SourceResolver() {
            @Override
            public boolean supports(ContentSource source) {
                return true;
            }

            @Override
            public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
                CompletableFuture<FrameProvider> custom = pendingResolve.get();
                if (custom != null) {
                    return custom;
                }

                return CompletableFuture.completedFuture(new PushedFrameProvider() {
                    @Override
                    public void start(FrameReceiver receiver) {
                        receiver.submit(new IndexedFrame(
                                context.layout().columns(),
                                context.layout().rows(),
                                FrameFixtures.solid(context.layout().mapCount(), (byte) 4)));
                    }

                    @Override
                    public void close() {}
                });
            }
        });

        Plugin owner = TestPlugins.enabled("DemoPlugin");
        var spec = ScreenSpec.builder("RefreshOk", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .initialSource(ContentSource.image(Path.of("a.png"), RenderOptions.defaults()))
                .build();
        Screen screen = service.create(owner, spec);

        var reloadFuture = new CompletableFuture<FrameProvider>();
        pendingResolve.set(reloadFuture);

        CompletableFuture<Void> refreshed = screen.refresh();
        assertThat(refreshed).isNotDone();

        reloadFuture.complete(new PushedFrameProvider() {
            @Override
            public void start(FrameReceiver receiver) {
                receiver.submit(new IndexedFrame(1, 1, FrameFixtures.solid(1, (byte) 8)));
            }

            @Override
            public void close() {}
        });

        assertThat(refreshed.get(2, TimeUnit.SECONDS)).isNull();
        assertThat(refreshed).isCompletedWithValue(null);
    }

    @Test
    void refusesDisabledOwnerAndCancelledCreationEvent() {
        var service = createService(
                event -> {
                    if (event instanceof ScreenCreateEvent create) {
                        create.setCancelled(true);
                    }
                },
                count -> new int[] {100});
        var spec = ScreenSpec.builder("Lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .build();

        assertThatThrownBy(() -> service.create(TestPlugins.disabled("OffPlugin"), spec))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.create(TestPlugins.enabled("OnPlugin"), spec))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cancelled");
    }

    @Test
    void removesAllScreensOwnedByADisablingPlugin() {
        var nextEntityId = new AtomicInteger(1_000);
        var service = createService(ignored -> {}, count -> {
            int[] ids = new int[count];
            for (int i = 0; i < count; i++) {
                ids[i] = nextEntityId.getAndIncrement();
            }
            return ids;
        });
        Plugin pluginA = TestPlugins.enabled("PluginA");
        Plugin pluginB = TestPlugins.enabled("PluginB");
        var geometry = new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1);

        service.create(pluginA, ScreenSpec.builder("a1", geometry).build());
        service.create(pluginA, ScreenSpec.builder("a2", geometry).build());
        service.create(pluginB, ScreenSpec.builder("b1", geometry).build());

        service.removeScreensOfOwner(pluginA);

        assertThat(service.screens().stream().map(Screen::id)).containsExactly("b1");
    }

    @Test
    void cancelsPerPlayerSetSourceWhenListenerCancelsSourceChangeEvent() {
        var seenChange = new AtomicReference<ScreenSourceChangeEvent>();
        var service = createService(
                event -> {
                    if (event instanceof ScreenSourceChangeEvent change
                            && change.player().isPresent()) {
                        seenChange.set(change);
                        change.setCancelled(true);
                    }
                },
                count -> new int[] {700});
        Plugin owner = TestPlugins.enabled("DemoPlugin");
        var spec = ScreenSpec.builder("Lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1))
                .build();
        Screen screen = service.create(owner, spec);
        ContentSource global = ContentSource.image(Path.of("global.png"), RenderOptions.defaults());
        ContentSource personal = ContentSource.image(Path.of("personal.png"), RenderOptions.defaults());

        screen.setSource(global);
        screen.setSource(PLAYER_ID, personal);

        assertThat(seenChange.get()).isNotNull();
        assertThat(seenChange.get().player()).contains(PLAYER_ID);
        assertThat(seenChange.get().source()).contains(personal);
        assertThat(screen.source(PLAYER_ID)).contains(global);
    }

    private BukkitScreenService createService(
            Consumer<Event> eventConsumer, java.util.function.IntFunction<int[]> entityIdAllocator) {
        var scheduler = new FakeTaskScheduler();
        var ticker = new ManualTicker();
        var events = new BukkitEvents(eventConsumer, () -> true, ignored -> true, 64, ticker, System.getLogger("test"));
        engine = new Engine(
                EngineSettings.defaults(),
                CoreMapPalette.minecraft1_21(),
                new FakeTransport(),
                scheduler,
                ticker,
                events,
                System.getLogger("test"));
        var tracker = new PlayerTracker(engine, scheduler);

        return new BukkitScreenService(engine, events, tracker, Runnable::run, entityIdAllocator);
    }

    private static final class TestPlugins {
        private static Plugin enabled(String name) {
            return create(name, true);
        }

        private static Plugin disabled(String name) {
            return create(name, false);
        }

        private static Plugin create(String name, boolean enabled) {
            return (Plugin) java.lang.reflect.Proxy.newProxyInstance(
                    Plugin.class.getClassLoader(),
                    new Class<?>[] {Plugin.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getName" -> name;
                        case "isEnabled" -> enabled;
                        case "equals" -> args[0] instanceof Plugin other && name.equals(other.getName());
                        case "hashCode" -> name.hashCode();
                        case "toString" -> "TestPlugin[" + name + "]";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }
}
