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

package party.maigo.visiondisplay.cli.ffmpeg;

import party.maigo.visiondisplay.api.exception.VisionDisplayException;

/** Unchecked exception thrown when FFmpeg fails to launch, stream frames or exit cleanly (S10). */
final class FfmpegException extends VisionDisplayException {
    FfmpegException(String message) {
        super(message);
    }

    FfmpegException(String message, Throwable cause) {
        super(message, cause);
    }
}
