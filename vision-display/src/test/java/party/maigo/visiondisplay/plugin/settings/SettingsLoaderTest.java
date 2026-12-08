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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ResourceBundle;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class SettingsLoaderTest {
    @Test
    void loadsValidSettingsWithUnits(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                engine:
                  max-fps: 15
                  broadcast-threads: 4
                  media-threads: 3
                  view-distance: 96
                  update-distance: 64
                  bandwidth-per-viewer: 4MB
                  bandwidth-total: 64MB
                  map-id-start: 2000000
                limits:
                  max-screen-size: 8x6
                  max-screens: 32
                  max-image-pixels: 8000000
                  max-local-file-bytes: 8MB
                  max-total-memory: 128MB
                """);

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).isEmpty();
        assertThat(result.engineErrors()).isEmpty();
        assertThat(result.warnings()).isEmpty();
        assertThat(result.settings().engine().maxFps()).isEqualTo(15);
        assertThat(result.settings().engine().broadcastThreads()).isEqualTo(4);
        assertThat(result.settings().media().mediaThreads()).isEqualTo(3);
        assertThat(result.settings().viewDistance()).isEqualTo(96);
        assertThat(result.settings().updateDistance()).isEqualTo(64);
        assertThat(result.settings().engine().bandwidthPerViewerBytes()).isEqualTo(4L * 1024 * 1024);
        assertThat(result.settings().engine().bandwidthTotalBytes()).isEqualTo(64L * 1024 * 1024);
        assertThat(result.settings().engine().mapIdStart()).isEqualTo(2_000_000);
        assertThat(result.settings().engine().maxScreenColumns()).isEqualTo(8);
        assertThat(result.settings().engine().maxScreenRows()).isEqualTo(6);
        assertThat(result.settings().engine().maxScreens()).isEqualTo(32);
        assertThat(result.settings().media().maxImagePixels()).isEqualTo(8_000_000);
        assertThat(result.settings().media().maxLocalFileBytes()).isEqualTo(8L * 1024 * 1024);
        assertThat(result.settings().engine().maxTotalMemoryBytes()).isEqualTo(128L * 1024 * 1024);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "unlimited", "''", "513", "99999999999999999999"})
    void refusesInvalidLimitValueForMaxScreens(String invalidValue, @TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                limits:
                  max-screens: %s
                """.formatted(invalidValue));

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).anyMatch(error -> error.contains("limits.max-screens"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0MB", "-2MB", "unlimited", "20MB", "1024", "999999999999999999GB"})
    void refusesInvalidByteSizeForBandwidthPerViewer(String invalidValue, @TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                engine:
                  bandwidth-per-viewer: %s
                """.formatted(invalidValue));

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.engineErrors()).anyMatch(error -> error.contains("engine.bandwidth-per-viewer"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0x9", "16x0", "-1x4", "33x9", "16x33", "unlimited", "16"})
    void refusesInvalidScreenSize(String invalidValue, @TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                limits:
                  max-screen-size: %s
                """.formatted(invalidValue));

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).anyMatch(error -> error.contains("limits.max-screen-size"));
    }

    @Test
    void refusesStartupWhenLimitKeyIsInvalid(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                limits:
                  max-image-pixels: 0
                """);
        var logger = noopLogger();

        assertThatThrownBy(() -> SettingsLoader.loadForStartup(tempDir, logger))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("config.yml");
    }

    @Test
    void fallsBackToDefaultAtStartupWhenEngineKeyIsInvalid(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                engine:
                  max-fps: 999
                """);
        var logger = noopLogger();

        PluginSettings settings = SettingsLoader.loadForStartup(tempDir, logger);

        assertThat(settings.engine().maxFps())
                .isEqualTo(PluginSettings.defaults().engine().maxFps());
    }

    @Test
    void warnsOnUnknownKeyAndReportsMissingFile(@TempDir Path tempDir) throws IOException {
        SettingsLoader.LoadResult missing = SettingsLoader.load(tempDir);
        assertThat(missing.engineErrors()).anyMatch(error -> error.contains("config.yml"));

        Files.writeString(tempDir.resolve("config.yml"), """
                engine:
                  unknown-option: 42
                """);

        SettingsLoader.LoadResult withUnknown = SettingsLoader.load(tempDir);

        assertThat(withUnknown.limitErrors()).isEmpty();
        assertThat(withUnknown.engineErrors()).isEmpty();
        assertThat(withUnknown.warnings()).anyMatch(warning -> warning.contains("engine.unknown-option"));
    }

    @Test
    void loadsValidUrlSectionAndNormalizesHostLists(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                url:
                  max-download: 16MB
                  connect-timeout: 10s
                  timeout: 30s
                  max-redirects: 5
                  max-concurrent: 12
                  max-concurrent-per-host: 4
                  min-refresh: 15s
                  allowed-hosts:
                    - "CDN.Example.COM."
                  allowed-internal-hosts:
                    - "Assets.Internal"
                """);

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).isEmpty();
        assertThat(result.engineErrors()).isEmpty();
        assertThat(result.warnings()).isEmpty();
        assertThat(result.settings().url().maxDownloadBytes()).isEqualTo(16L * 1024 * 1024);
        assertThat(result.settings().url().connectTimeout()).isEqualTo(java.time.Duration.ofSeconds(10));
        assertThat(result.settings().url().timeout()).isEqualTo(java.time.Duration.ofSeconds(30));
        assertThat(result.settings().url().maxRedirects()).isEqualTo(5);
        assertThat(result.settings().url().maxConcurrent()).isEqualTo(12);
        assertThat(result.settings().url().maxConcurrentPerHost()).isEqualTo(4);
        assertThat(result.settings().url().minRefresh()).isEqualTo(java.time.Duration.ofSeconds(15));
        assertThat(result.settings().url().allowedHosts()).containsExactly("cdn.example.com");
        assertThat(result.settings().url().allowedInternalHosts()).containsExactly("assets.internal");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0s", "-5s", "unlimited", "61s", "10", "999999999999999h"})
    void refusesInvalidUrlTimeoutAndStopsStartup(String invalidValue, @TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                url:
                  timeout: %s
                """.formatted(invalidValue));

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).anyMatch(error -> error.contains("url.timeout"));
        assertThatThrownBy(() -> SettingsLoader.loadForStartup(tempDir, noopLogger()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesWildcardOrPortInUrlHostLists(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                url:
                  allowed-hosts:
                    - "*.example.com"
                  allowed-internal-hosts:
                    - "internal.local:8080"
                """);

        SettingsLoader.LoadResult result = SettingsLoader.load(tempDir);

        assertThat(result.limitErrors()).anyMatch(error -> error.contains("url.allowed-hosts"));
        assertThat(result.limitErrors()).anyMatch(error -> error.contains("url.allowed-internal-hosts"));
    }

    @Test
    void loadsGifFrameAndAnimationMemoryLimitsAndRejectsOverCeiling(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
                limits:
                  max-gif-frames: 1200
                  max-animation-memory: 64MB
                """);

        SettingsLoader.LoadResult valid = SettingsLoader.load(tempDir);
        assertThat(valid.limitErrors()).isEmpty();
        assertThat(valid.settings().media().maxGifFrames()).isEqualTo(1200);
        assertThat(valid.settings().media().maxAnimationMemoryBytes()).isEqualTo(64L * 1024 * 1024);

        Files.writeString(tempDir.resolve("config.yml"), """
                limits:
                  max-gif-frames: 3601
                  max-animation-memory: 129MB
                """);

        SettingsLoader.LoadResult invalid = SettingsLoader.load(tempDir);
        assertThat(invalid.limitErrors()).anyMatch(e -> e.contains("limits.max-gif-frames"));
        assertThat(invalid.limitErrors()).anyMatch(e -> e.contains("limits.max-animation-memory"));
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
