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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class LogSanitizerTest {
    @Test
    void stripsControlCharactersBeforeLogging() {
        String raw = "banner\r\n[INFO] forged\t\u0000\u001B[31m.png";

        String sanitized = LogSanitizer.sanitizeForLog(raw);

        assertThat(sanitized).isEqualTo("banner[INFO] forged[31m.png");
    }

    @Test
    void stripsSectionSignAndControlCharactersBeforeMessageInsertion() {
        String raw = "§cAdmin\nName\r\u0000&aTag";

        String sanitized = LogSanitizer.sanitizeForMessage(raw);

        assertThat(sanitized).isEqualTo("cAdminName&aTag");
    }
}
