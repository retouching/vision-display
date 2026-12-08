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

package party.maigo.visiondisplay.api.exception;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Base unchecked exception for Vision Display domain failures.
 *
 * <p>Subclasses represent runtime failures such as unreadable media, refused URLs or limits, and invalid {@code .vf}
 * files. Instances are immutable and safe to share across threads.
 *
 * @since 0.1.0
 */
public abstract class VisionDisplayException extends RuntimeException {
    /**
     * Creates an exception with a detail message.
     *
     * @param message the detail message
     * @throws NullPointerException if {@code message} is null
     * @since 0.1.0
     */
    protected VisionDisplayException(String message) {
        super(Objects.requireNonNull(message, "message"));
    }

    /**
     * Creates an exception with a detail message and an optional cause.
     *
     * @param message the detail message
     * @param cause the underlying cause, or {@code null} if none
     * @throws NullPointerException if {@code message} is null
     * @since 0.1.0
     */
    protected VisionDisplayException(String message, @Nullable Throwable cause) {
        super(Objects.requireNonNull(message, "message"), cause);
    }
}
