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

package party.maigo.visiondisplay.media.file;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;

/**
 * {@link PushedFrameProvider} for a decoded still image: pushes its single immutable {@link IndexedFrame} once when
 * started.
 */
final class StaticImageProvider implements PushedFrameProvider {
    private final IndexedFrame frame;
    private final AtomicBoolean closed = new AtomicBoolean();

    StaticImageProvider(IndexedFrame frame) {
        this.frame = Objects.requireNonNull(frame, "frame");
    }

    @Override
    public void start(FrameReceiver receiver) {
        Objects.requireNonNull(receiver, "receiver");

        if (!closed.get()) {
            receiver.submit(frame);
        }
    }

    @Override
    public void close() {
        closed.set(true);
    }
}
