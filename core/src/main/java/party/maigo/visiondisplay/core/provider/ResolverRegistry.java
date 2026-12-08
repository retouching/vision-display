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

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Thread-safe registry of {@link SourceResolver} instances populated at plugin enable.
 *
 * <p>Resolvers are queried in registration order; the first matching resolver handles the source.
 */
public final class ResolverRegistry {
    private final List<SourceResolver> resolvers = new CopyOnWriteArrayList<>();

    /** Creates an empty resolver registry. */
    public ResolverRegistry() {}

    /**
     * Registers a source resolver.
     *
     * @param resolver the resolver to add
     */
    public void register(SourceResolver resolver) {
        resolvers.add(Objects.requireNonNull(resolver, "resolver"));
    }

    /**
     * Resolves {@code source} using the first supporting resolver, or returns a failed future if none matches.
     *
     * @param source the content source
     * @param context the target screen layout and palette
     * @return a future completing with the resolved {@link FrameProvider}
     */
    public CompletableFuture<FrameProvider> resolve(ContentSource source, SourceContext context) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(context, "context");

        for (SourceResolver resolver : resolvers) {
            if (resolver.supports(source)) {
                return resolver.resolve(source, context);
            }
        }

        return CompletableFuture.failedFuture(new SourceLoadException(
                "no resolver registered for source type: " + source.getClass().getSimpleName()));
    }
}
