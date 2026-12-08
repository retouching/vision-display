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

package party.maigo.visiondisplay.core.provider;

import java.util.concurrent.CompletableFuture;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Turns a {@link ContentSource} into a {@link FrameProvider} asynchronously off the server and broadcast threads (P1).
 */
public interface SourceResolver {
    /**
     * Returns whether this resolver handles {@code source}.
     *
     * @param source the content source
     * @return {@code true} if this resolver can resolve {@code source}
     */
    boolean supports(ContentSource source);

    /**
     * Asynchronously resolves {@code source} into a {@link FrameProvider}.
     *
     * @param source the content source
     * @param context the target screen layout and palette
     * @return a future completing with the frame provider or failing with a {@code VisionDisplayException}
     */
    CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context);
}
