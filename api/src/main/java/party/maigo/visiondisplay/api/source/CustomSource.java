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

import java.util.Objects;

/**
 * Custom programmatic source driven by a {@link FrameProducer}.
 *
 * <p>Instances are immutable and safe to share across threads.
 *
 * @param producer the frame producer
 * @since 0.1.0
 */
public record CustomSource(FrameProducer producer) implements ContentSource {
    /**
     * Creates a custom source.
     *
     * @param producer the frame producer
     * @throws NullPointerException if {@code producer} is null
     * @since 0.1.0
     */
    public CustomSource {
        Objects.requireNonNull(producer, "producer");
    }
}
