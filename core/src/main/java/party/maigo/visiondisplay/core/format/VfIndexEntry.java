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

package party.maigo.visiondisplay.core.format;

/**
 * One 16-byte entry of the trailing {@code .vf} block index.
 *
 * @param blockOffset byte offset of the block header from the start of the file
 * @param firstFrameIndex zero-based index of the block's initial key frame
 */
public record VfIndexEntry(long blockOffset, int firstFrameIndex) {}
