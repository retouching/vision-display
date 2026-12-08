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

package party.maigo.visiondisplay.api.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class ContentSourceTest {
    @Test
    void createsAllFourSourceVariants() {
        var options = RenderOptions.defaults();
        var template = UrlTemplate.parse("https://cdn.example.com/banner.png");
        FrameProducer producer = sink -> {};

        ImageSource image = ContentSource.image(Path.of("poster.png"));
        UrlSource url = ContentSource.url(template, Duration.ofSeconds(15), options);
        VideoSource video = ContentSource.video(Path.of("intro.vf"));
        CustomSource custom = ContentSource.custom(producer);

        assertThat(image.file()).isEqualTo(Path.of("poster.png"));
        assertThat(image.options()).isEqualTo(options);
        assertThat(url.template()).isEqualTo(template);
        assertThat(url.refresh()).isEqualTo(Duration.ofSeconds(15));
        assertThat(video.file()).isEqualTo(Path.of("intro.vf"));
        assertThat(custom.producer()).isSameAs(producer);
    }

    @Test
    void refusesNegativeRefreshIntervalOnUrlSource() {
        var template = UrlTemplate.parse("https://cdn.example.com/banner.png");

        assertThatThrownBy(() -> ContentSource.url(template, Duration.ofSeconds(-1), RenderOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsZeroRefreshIntervalForOneShotUrlSource() {
        var template = UrlTemplate.parse("https://cdn.example.com/banner.png");

        UrlSource source = ContentSource.url(template, RenderOptions.defaults());

        assertThat(source.refresh()).isEqualTo(Duration.ZERO);
    }
}
