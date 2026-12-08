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

package party.maigo.visiondisplay.backend.bukkit.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.event.Event;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.event.PlaybackEndEvent;
import party.maigo.visiondisplay.api.event.ScreenCreateEvent;
import party.maigo.visiondisplay.api.event.ScreenRemoveEvent;
import party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent;
import party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent;
import party.maigo.visiondisplay.api.event.ScreenViewerEnterEvent;
import party.maigo.visiondisplay.api.event.ScreenViewerLeaveEvent;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.core.schedule.ManualTicker;

final class BukkitEventsTest {
    private static final UUID WORLD_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void dispatchesNonCancellableEventsInOrderOnDedicatedThreadAndStopsCleanly() throws InterruptedException {
        var received = new CopyOnWriteArrayList<String>();
        var threadName = new AtomicReference<String>();
        var done = new CountDownLatch(2);
        var logger = new RecordingLogger();

        var events = new BukkitEvents(
                event -> {
                    threadName.set(Thread.currentThread().getName());
                    if (event instanceof ScreenViewerEnterEvent enter) {
                        received.add(enter.screenId());
                        done.countDown();
                    }
                },
                () -> false,
                ignored -> true,
                16,
                System::nanoTime,
                logger);
        events.start();

        try {
            events.onViewerEnter("first", UUID.randomUUID());
            events.onViewerEnter("second", UUID.randomUUID());

            assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(received).containsExactly("first", "second");
            assertThat(threadName.get()).isEqualTo("VisionDisplay-events");
        } finally {
            events.stop(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
        }

        boolean stillAlive = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> "VisionDisplay-events".equals(thread.getName()) && thread.isAlive());
        assertThat(stillAlive).isFalse();
    }

    @Test
    void dropsOldestEventWhenQueueIsFullAndLogsOneWarningPerStateTransition() throws InterruptedException {
        var blockFirst = new CountDownLatch(1);
        var firstEntered = new CountDownLatch(1);
        var drained = new CountDownLatch(3);
        var received = new CopyOnWriteArrayList<String>();
        var logger = new RecordingLogger();

        var events = new BukkitEvents(
                event -> {
                    if (event instanceof ScreenViewerEnterEvent enter) {
                        if ("first".equals(enter.screenId())) {
                            firstEntered.countDown();
                            try {
                                blockFirst.await(2, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        received.add(enter.screenId());
                        drained.countDown();
                    }
                },
                () -> false,
                ignored -> true,
                2,
                System::nanoTime,
                logger);
        events.start();

        try {
            events.onViewerEnter("first", UUID.randomUUID());
            assertThat(firstEntered.await(2, TimeUnit.SECONDS)).isTrue();

            events.onViewerEnter("second", UUID.randomUUID());
            events.onViewerEnter("third", UUID.randomUUID());
            events.onViewerEnter("fourth", UUID.randomUUID());
            events.onViewerEnter("fifth", UUID.randomUUID());

            assertThat(events.droppedEvents()).isEqualTo(2L);
            assertThat(logger.warningCount()).isEqualTo(1);

            blockFirst.countDown();
            assertThat(drained.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(received).containsExactly("first", "fourth", "fifth");
        } finally {
            events.stop(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
        }

        assertThat(logger.warningCount()).isEqualTo(2);
    }

    @Test
    void skipsBuildingEventsWhenNoListenersAreRegistered() {
        var called = new AtomicBoolean();
        var events = new BukkitEvents(
                ignored -> called.set(true),
                () -> true,
                ignored -> false,
                16,
                new ManualTicker(),
                new RecordingLogger());

        boolean allowed = events.fireCreate("lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1));

        assertThat(allowed).isTrue();
        assertThat(called.get()).isFalse();
    }

    @Test
    void respectsCancellationOnCancellableCreateEvent() {
        var events = new BukkitEvents(
                event -> {
                    if (event instanceof ScreenCreateEvent create) {
                        create.setCancelled(true);
                    }
                },
                () -> true,
                ignored -> true,
                16,
                new ManualTicker(),
                new RecordingLogger());

        boolean allowed = events.fireCreate("lobby", new ScreenGeometry(WORLD_ID, 0, 64, 0, ScreenFacing.SOUTH, 1, 1));

        assertThat(allowed).isFalse();
    }

    @Test
    void dispatchesAllFiveNonCancellableEventsInOrderOnDedicatedThread() throws InterruptedException {
        var received = new CopyOnWriteArrayList<Event>();
        var done = new CountDownLatch(5);
        var logger = new RecordingLogger();
        UUID player = UUID.randomUUID();

        var events = new BukkitEvents(
                event -> {
                    received.add(event);
                    done.countDown();
                },
                () -> false,
                ignored -> true,
                BukkitEvents.EVENT_QUEUE,
                System::nanoTime,
                logger);
        events.start();

        try {
            events.onViewerEnter("main", player);
            events.onViewerLeave("main", player);
            events.onSourceError("main", ContentSource.image(Path.of("a.png")), new SourceLoadException("bad"));
            events.onPlaybackEnd("main");
            events.fireRemove("main");

            assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(received)
                    .hasSize(5)
                    .allSatisfy(event -> assertThat(event.isAsynchronous()).isTrue());
            assertThat(received.get(0)).isInstanceOf(ScreenViewerEnterEvent.class);
            assertThat(received.get(1)).isInstanceOf(ScreenViewerLeaveEvent.class);
            assertThat(received.get(2)).isInstanceOf(ScreenSourceErrorEvent.class);
            assertThat(received.get(3)).isInstanceOf(PlaybackEndEvent.class);
            assertThat(received.get(4)).isInstanceOf(ScreenRemoveEvent.class);
        } finally {
            events.stop(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
        }
    }

    @Test
    void firesCancellableSourceChangeEventWithAsyncFlagMatchingCallingThread() {
        var seen = new AtomicReference<ScreenSourceChangeEvent>();
        UUID player = UUID.randomUUID();
        ContentSource source = ContentSource.image(Path.of("a.png"));

        var events = new BukkitEvents(
                event -> {
                    if (event instanceof ScreenSourceChangeEvent change) {
                        seen.set(change);
                        change.setCancelled(true);
                    }
                },
                () -> false,
                ignored -> true,
                16,
                new ManualTicker(),
                new RecordingLogger());

        boolean allowed = events.fireSourceChange("lobby", player, source);

        assertThat(allowed).isFalse();
        assertThat(seen.get()).isNotNull();
        assertThat(seen.get().isAsynchronous()).isTrue();
        assertThat(seen.get().player()).contains(player);
        assertThat(seen.get().source()).contains(source);
    }

    @Test
    void isolatesThrowingListenerWithoutStoppingEventThread() throws InterruptedException {
        var secondDelivered = new CountDownLatch(1);
        var logger = new RecordingLogger();

        var events = new BukkitEvents(
                event -> {
                    if (event instanceof ScreenViewerEnterEvent enter && "boom".equals(enter.screenId())) {
                        throw new IllegalStateException("listener bug");
                    }
                    if (event instanceof ScreenRemoveEvent remove && "after".equals(remove.screenId())) {
                        secondDelivered.countDown();
                    }
                },
                () -> false,
                ignored -> true,
                16,
                System::nanoTime,
                logger);
        events.start();

        try {
            events.onViewerEnter("boom", UUID.randomUUID());
            events.fireRemove("after");

            assertThat(secondDelivered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(logger.warningCount()).isEqualTo(1);
        } finally {
            events.stop(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
        }
    }

    private static final class RecordingLogger implements System.Logger {
        private final List<Level> levels = new CopyOnWriteArrayList<>();

        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            levels.add(level);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            levels.add(level);
        }

        private long warningCount() {
            return levels.stream().filter(level -> level == Level.WARNING).count();
        }
    }
}
