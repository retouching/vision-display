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

package party.maigo.visiondisplay.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class VisionDisplayCliTest {
    @Test
    void printsUsageAndReturnsZeroForHelp() {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();

        int code = VisionDisplayCli.run(
                new String[] {"--help"},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertThat(code).isEqualTo(0);
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("encode", "info", "verify", "preview");
        assertThat(err.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void returnsNonZeroAndPrintsErrorForInvalidCommandAndCorruptFile(@TempDir Path tempDir) throws IOException {
        Path badFile = Files.write(tempDir.resolve("bad.vf"), new byte[] {1, 2, 3});
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();

        int usageCode = VisionDisplayCli.run(
                new String[] {"bogus"},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        int verifyCode = VisionDisplayCli.run(
                new String[] {"verify", badFile.toString()},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertThat(usageCode).isNotEqualTo(0);
        assertThat(verifyCode).isNotEqualTo(0);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("Error:");
    }
}
