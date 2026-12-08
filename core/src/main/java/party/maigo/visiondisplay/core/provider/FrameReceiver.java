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

/**
 * Callback through which a {@link PushedFrameProvider} publishes frames or reports failures to its content group.
 *
 * <p>Thread-safe: methods may be called from any thread and never block.
 */
public interface FrameReceiver {
    /**
     * Publishes a new complete indexed frame, replacing any unapplied pending frame (P4).
     *
     * @param frame the tile-ordered indexed frame
     */
    void submit(IndexedFrame frame);

    /**
     * Reports an asynchronous source failure to the owning content group.
     *
     * @param failure the failure exception
     */
    void fail(RuntimeException failure);
}
