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

/**
 * Produces the frames of a custom source.
 *
 * <p>Vision Display calls this producer on a virtual thread, never on a server thread: the method may block. An
 * exception it throws ends the source and fires a
 * {@link party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent}.
 *
 * @since 0.1.0
 */
@FunctionalInterface
public interface FrameProducer {
    /**
     * Submits frames to a sink for as long as the source lives.
     *
     * @param sink the sink that receives the frames; it may be used from any thread
     * @since 0.1.0
     */
    void produce(FrameSink sink);
}
