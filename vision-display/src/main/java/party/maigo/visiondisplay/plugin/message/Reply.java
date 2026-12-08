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

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Thread-safe handle that delivers formatted command replies back to a sender on the sender's server thread (P2).
 *
 * <p>Does not retain a Bukkit {@code CommandSender} or {@code Player} instance across asynchronous boundaries.
 */
public final class Reply {
    private final Consumer<String> sink;

    /**
     * Creates a reply backed by the given delivery action.
     *
     * @param sink delivery action dispatching a message on the appropriate thread
     */
    public Reply(Consumer<String> sink) {
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    /**
     * Sends a formatted message to the target sender.
     *
     * @param message the formatted message
     */
    public void send(String message) {
        Objects.requireNonNull(message, "message");
        sink.accept(message);
    }
}
