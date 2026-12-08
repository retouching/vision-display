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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import party.maigo.visiondisplay.core.schedule.ManualTicker;
import party.maigo.visiondisplay.plugin.message.Messages;
import party.maigo.visiondisplay.plugin.message.MessagesLoader;
import party.maigo.visiondisplay.plugin.message.Reply;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;
import party.maigo.visiondisplay.plugin.storage.MediaFileIndex;

final class StartedPluginTest {
    @Test
    void stopsRegisteredStepsInReverseOrderAndIsolatesFailures() {
        var ticker = new ManualTicker();
        var logger = new PluginSystemLogger(Logger.getAnonymousLogger());
        List<String> executed = new ArrayList<>();
        List<LongConsumer> stops = List.of(
                deadline -> executed.add("third"),
                deadline -> {
                    executed.add("second");
                    throw new IllegalStateException("stop failed");
                },
                deadline -> executed.add("first"));
        var started = new StartedPlugin(stops, ticker, logger);

        started.stop();
        started.stop();

        assertThat(executed).containsExactly("third", "second", "first");
    }

    @Test
    void rollsBackAlreadyStartedStepsWhenStartupFails() {
        var ticker = new ManualTicker();
        var logger = new PluginSystemLogger(Logger.getAnonymousLogger());
        Deque<LongConsumer> stops = new ArrayDeque<>();
        List<String> rolledBack = new ArrayList<>();

        assertThatThrownBy(() -> StartedPlugin.runWithRollback(stops, ticker, logger, () -> {
                    stops.addFirst(deadline -> rolledBack.add("engine"));
                    stops.addFirst(deadline -> rolledBack.add("resolver"));
                    throw new IllegalStateException("storage failed");
                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("storage failed");

        assertThat(rolledBack).containsExactly("resolver", "engine");
    }

    @Test
    void reloadRefusesInvalidConfigAndKeepsPreviousSettingsAndMessages(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                engine:
                  max-fps: 0
                """);
        Files.writeString(tempDir.resolve("messages.yml"), "prefix: \"&bNEW \"\n");

        PluginSettings originalSettings = PluginSettings.defaults();
        Messages originalMessages = MessagesLoader.defaults();
        var settingsRef = new AtomicReference<>(originalSettings);
        var messagesRef = new AtomicReference<>(originalMessages);
        List<String> replies = new ArrayList<>();
        var logger = new PluginSystemLogger(Logger.getAnonymousLogger());

        StartedPlugin.reloadAsync(
                tempDir,
                tempDir.resolve("media"),
                new MediaFileIndex(),
                settingsRef,
                messagesRef,
                Runnable::run,
                new Reply(replies::add),
                logger);

        assertThat(settingsRef.get()).isSameAs(originalSettings);
        assertThat(messagesRef.get()).isSameAs(originalMessages);
        assertThat(replies).anyMatch(line -> line.contains("engine.max-fps"));
    }

    @Test
    void lifoShutdownOrderStopsCommandsAndStorageBeforeEngineBeforeResolversBeforeIoAndEvents() {
        var ticker = new ManualTicker();
        var logger = new PluginSystemLogger(Logger.getAnonymousLogger());
        List<String> order = new ArrayList<>();
        var engineStopped = new java.util.concurrent.atomic.AtomicBoolean();
        var ioStopped = new java.util.concurrent.atomic.AtomicBoolean();

        LongConsumer stopEngine = deadline -> {
            if (engineStopped.compareAndSet(false, true)) {
                order.add("engine");
            }
        };
        LongConsumer stopIoAndEvents = deadline -> {
            if (ioStopped.compareAndSet(false, true)) {
                order.add("io-and-events");
            }
        };
        LongConsumer stopFullEngine = deadline -> {
            stopEngine.accept(deadline);
            stopIoAndEvents.accept(deadline);
        };

        Deque<LongConsumer> stops = new ArrayDeque<>();
        stops.addFirst(stopFullEngine);
        stops.addFirst(deadline -> order.add("image-resolver"));
        stops.addFirst(deadline -> order.add("url-resolver"));
        stops.addFirst(deadline -> order.add("custom-resolver"));
        stops.addFirst(deadline -> order.add("video-resolver"));
        stops.addFirst(stopEngine);
        stops.addFirst(deadline -> order.add("service"));
        stops.addFirst(deadline -> order.add("storage-drain"));
        stops.addFirst(deadline -> order.add("world-listener"));
        stops.addFirst(deadline -> order.add("command"));

        var started = new StartedPlugin(List.copyOf(stops), ticker, logger);
        started.stop();

        assertThat(order)
                .containsExactly(
                        "command",
                        "world-listener",
                        "storage-drain",
                        "service",
                        "engine",
                        "video-resolver",
                        "custom-resolver",
                        "url-resolver",
                        "image-resolver",
                        "io-and-events");
    }
}
