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

package party.maigo.visiondisplay.media.url;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;

/**
 * Streaming {@link HttpResponse.BodySubscriber} that enforces {@code url.max-download} and refuses non-identity
 * {@code Content-Encoding} before reading or sizing allocations from untrusted headers (S4, P10).
 *
 * <p>Confined to the Reactive Streams callbacks invoked sequentially by {@code HttpClient}.
 */
final class BoundedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
    private static final int INITIAL_BUFFER_BYTES = 4096;

    private final long maxBytes;
    private final CompletableFuture<byte[]> body = new CompletableFuture<>();
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream(INITIAL_BUFFER_BYTES);
    private final @Nullable SourceRefusedException immediateRefusal;
    private Flow.@Nullable Subscription subscription;
    private long receivedBytes;
    private boolean finished;

    BoundedBodySubscriber(HttpResponse.ResponseInfo info, long maxBytes) {
        this.maxBytes = maxBytes;
        this.immediateRefusal = checkHeaders(info, maxBytes);
    }

    @Override
    public CompletionStage<byte[]> getBody() {
        return body;
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
        this.subscription = subscription;

        if (immediateRefusal != null) {
            finished = true;
            subscription.cancel();
            body.completeExceptionally(immediateRefusal);
            return;
        }

        subscription.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
        if (finished) {
            return;
        }

        for (ByteBuffer chunk : items) {
            int remaining = chunk.remaining();
            if (remaining == 0) {
                continue;
            }

            if (receivedBytes > maxBytes - remaining) {
                failRefused("url refused: response exceeds max-download");
                return;
            }

            receivedBytes += remaining;
            copyIntoBuffer(chunk, remaining);
        }

        Flow.Subscription current = subscription;
        if (current != null && !finished) {
            current.request(1);
        }
    }

    @Override
    public void onError(Throwable throwable) {
        if (finished) {
            return;
        }

        finished = true;
        body.completeExceptionally(throwable);
    }

    @Override
    public void onComplete() {
        if (finished) {
            return;
        }

        finished = true;
        body.complete(buffer.toByteArray());
    }

    private void copyIntoBuffer(ByteBuffer chunk, int remaining) {
        if (chunk.hasArray()) {
            buffer.write(chunk.array(), chunk.arrayOffset() + chunk.position(), remaining);
            chunk.position(chunk.limit());
            return;
        }

        byte[] copy = new byte[remaining];
        chunk.get(copy);
        buffer.write(copy, 0, copy.length);
    }

    private void failRefused(String message) {
        finished = true;
        Flow.Subscription current = subscription;
        if (current != null) {
            current.cancel();
        }
        body.completeExceptionally(new SourceRefusedException(message));
    }

    private static @Nullable SourceRefusedException checkHeaders(HttpResponse.ResponseInfo info, long maxBytes) {
        List<String> encodings = info.headers().allValues("Content-Encoding");
        for (String encoding : encodings) {
            String trimmed = encoding.trim();
            if (!trimmed.isEmpty() && !trimmed.equalsIgnoreCase("identity")) {
                return new SourceRefusedException("url refused: compressed Content-Encoding is not allowed");
            }
        }

        Optional<String> contentLengthHeader = info.headers().firstValue("Content-Length");
        if (contentLengthHeader.isPresent()) {
            try {
                long declared = Long.parseLong(contentLengthHeader.get().trim());
                if (declared < 0 || declared > maxBytes) {
                    return new SourceRefusedException("url refused: response exceeds max-download");
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed Content-Length and enforce the limit on actual streamed bytes.
            }
        }

        return null;
    }
}
