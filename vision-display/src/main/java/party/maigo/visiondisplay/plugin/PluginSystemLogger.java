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

import java.text.MessageFormat;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.logging.Logger;
import org.jspecify.annotations.Nullable;

/**
 * {@link System.Logger} adapter delegating to the plugin's {@link java.util.logging.Logger}.
 *
 * <p>Maps {@code ERROR -> SEVERE}, {@code WARNING -> WARNING}, {@code INFO -> INFO}, and {@code DEBUG/TRACE -> FINE}.
 */
final class PluginSystemLogger implements System.Logger {
    private final Logger delegate;

    PluginSystemLogger(Logger delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String getName() {
        String name = delegate.getName();

        return name != null ? name : "VisionDisplay";
    }

    @Override
    public boolean isLoggable(Level level) {
        return delegate.isLoggable(toJulLevel(level));
    }

    @Override
    public void log(Level level, @Nullable ResourceBundle bundle, @Nullable String msg, @Nullable Throwable thrown) {
        java.util.logging.Level julLevel = toJulLevel(level);
        if (!delegate.isLoggable(julLevel)) {
            return;
        }

        String text = resolveBundle(bundle, msg);

        if (thrown != null) {
            delegate.log(julLevel, text, thrown);
        } else {
            delegate.log(julLevel, text);
        }
    }

    @Override
    public void log(
            Level level,
            @Nullable ResourceBundle bundle,
            @Nullable String format,
            @Nullable Object @Nullable ... params) {
        java.util.logging.Level julLevel = toJulLevel(level);
        if (!delegate.isLoggable(julLevel)) {
            return;
        }

        String pattern = resolveBundle(bundle, format);
        String rendered = params != null && params.length > 0 ? MessageFormat.format(pattern, params) : pattern;
        delegate.log(julLevel, rendered);
    }

    private static java.util.logging.Level toJulLevel(Level level) {
        return switch (level) {
            case ALL -> java.util.logging.Level.ALL;
            case TRACE, DEBUG -> java.util.logging.Level.FINE;
            case INFO -> java.util.logging.Level.INFO;
            case WARNING -> java.util.logging.Level.WARNING;
            case ERROR -> java.util.logging.Level.SEVERE;
            case OFF -> java.util.logging.Level.OFF;
        };
    }

    private static String resolveBundle(@Nullable ResourceBundle bundle, @Nullable String key) {
        if (key == null) {
            return "";
        }
        if (bundle != null && bundle.containsKey(key)) {
            return bundle.getString(key);
        }

        return key;
    }
}
