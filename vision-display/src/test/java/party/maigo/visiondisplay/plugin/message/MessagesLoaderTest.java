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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MessagesLoaderTest {
    @Test
    void translatesColorCodesOnTemplateOnlyAndSanitizesInsertedValues(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("messages.yml"), """
                prefix: "&8[&bVD&8] &r"
                screen-removed: "&aRemoved {id}."
                """);

        MessagesLoader.LoadResult result = MessagesLoader.load(tempDir);

        assertThat(result.errors()).isEmpty();
        assertThat(result.warnings()).isEmpty();
        String rendered = result.messages().screenRemoved("&c§4hall\nnext");
        assertThat(rendered).isEqualTo("§8[§bVD§8] §r§aRemoved &c4hallnext.");
    }

    @Test
    void reportsErrorForInvalidYamlSyntax(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("messages.yml"), "prefix: [unclosed\n");

        MessagesLoader.LoadResult result = MessagesLoader.load(tempDir);

        assertThat(result.errors()).isNotEmpty();
    }

    @Test
    void warnsOnUnknownKeyAndRejectsNonStringValue(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("messages.yml"), """
                prefix: "&a"
                unknown-key: "extra"
                screen-removed:
                  nested: true
                """);

        MessagesLoader.LoadResult result = MessagesLoader.load(tempDir);

        assertThat(result.warnings()).anyMatch(warning -> warning.contains("unknown-key"));
        assertThat(result.errors()).anyMatch(error -> error.contains("screen-removed"));
    }
}
