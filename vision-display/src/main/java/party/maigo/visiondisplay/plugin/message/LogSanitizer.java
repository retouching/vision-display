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

package party.maigo.visiondisplay.plugin.message;

import java.util.Objects;

/** Strips control characters and formatting codes from untrusted text (S19). */
public final class LogSanitizer {
    private static final char SECTION_SIGN = '\u00A7';

    private LogSanitizer() {}

    /**
     * Removes all ISO control characters from an untrusted value before it enters a log line (S19).
     *
     * @param value the raw text
     * @return the text without control characters
     */
    public static String sanitizeForLog(String value) {
        Objects.requireNonNull(value, "value");

        var result = new StringBuilder(value.length());

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!Character.isISOControl(c)) {
                result.append(c);
            }
        }

        return result.toString();
    }

    /**
     * Removes section signs ({@code §}) and ISO control characters from a value before inserting it into a player
     * message template.
     *
     * @param value the raw value
     * @return the sanitised value
     */
    public static String sanitizeForMessage(String value) {
        Objects.requireNonNull(value, "value");

        var result = new StringBuilder(value.length());

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != SECTION_SIGN && !Character.isISOControl(c)) {
                result.append(c);
            }
        }

        return result.toString();
    }
}
