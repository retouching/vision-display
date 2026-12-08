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

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

final class PluginSystemLoggerTest {
    @ParameterizedTest
    @CsvSource({"ERROR, SEVERE", "WARNING, WARNING", "INFO, INFO", "DEBUG, FINE", "TRACE, FINE"})
    void mapsSystemLoggerLevelsToJulLevels(System.Logger.Level systemLevel, String expectedJulLevel) {
        Logger delegate = Logger.getAnonymousLogger();
        delegate.setUseParentHandlers(false);
        delegate.setLevel(Level.ALL);
        List<LogRecord> records = new ArrayList<>();
        delegate.addHandler(new RecordingHandler(records));
        var logger = new PluginSystemLogger(delegate);

        logger.log(systemLevel, "screen {0} ready", "hall");

        assertThat(records).hasSize(1);
        assertThat(records.getFirst().getLevel()).isEqualTo(Level.parse(expectedJulLevel));
        assertThat(records.getFirst().getMessage()).isEqualTo("screen hall ready");
    }

    @Test
    void forwardsThrowableWithMappedLevel() {
        Logger delegate = Logger.getAnonymousLogger();
        delegate.setUseParentHandlers(false);
        delegate.setLevel(Level.ALL);
        List<LogRecord> records = new ArrayList<>();
        delegate.addHandler(new RecordingHandler(records));
        var logger = new PluginSystemLogger(delegate);
        var failure = new IllegalStateException("boom");

        logger.log(System.Logger.Level.ERROR, "failed", failure);

        assertThat(records).hasSize(1);
        assertThat(records.getFirst().getLevel()).isEqualTo(Level.SEVERE);
        assertThat(records.getFirst().getThrown()).isSameAs(failure);
    }

    private static final class RecordingHandler extends Handler {
        private final List<LogRecord> records;

        private RecordingHandler(List<LogRecord> records) {
            this.records = records;
        }

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }
}
