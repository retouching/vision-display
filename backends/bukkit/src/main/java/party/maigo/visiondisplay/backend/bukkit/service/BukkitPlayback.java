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

package party.maigo.visiondisplay.backend.bukkit.service;

import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import party.maigo.visiondisplay.api.playback.Playback;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.core.engine.Engine;

/** Package-private {@link Playback} controller delegating to {@link Engine}. */
final class BukkitPlayback implements Playback {
    private final String screenId;
    private final Engine engine;
    private final BooleanSupplier removedCheck;
    private volatile PlaybackState state = PlaybackState.STOPPED;
    private volatile Duration position = Duration.ZERO;
    private volatile Duration duration = Duration.ZERO;
    private volatile boolean looping;

    BukkitPlayback(String screenId, Engine engine, BooleanSupplier removedCheck) {
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.removedCheck = Objects.requireNonNull(removedCheck, "removedCheck");
    }

    @Override
    public PlaybackState state() {
        return state;
    }

    @Override
    public Duration position() {
        return position;
    }

    @Override
    public Duration duration() {
        return duration;
    }

    @Override
    public boolean isLooping() {
        return looping;
    }

    @Override
    public void play() {
        requireActive();
        state = PlaybackState.PLAYING;
        engine.setPlaybackState(screenId, PlaybackState.PLAYING);
    }

    @Override
    public void pause() {
        requireActive();
        state = PlaybackState.PAUSED;
        engine.setPlaybackState(screenId, PlaybackState.PAUSED);
    }

    @Override
    public void seek(Duration target) {
        Objects.requireNonNull(target, "position");
        if (target.isNegative()) {
            throw new IllegalArgumentException("position must not be negative: " + target);
        }

        requireActive();
        position = target;
        engine.seek(screenId, target.toNanos());
    }

    @Override
    public void setLooping(boolean looping) {
        requireActive();
        this.looping = looping;
    }

    private void requireActive() {
        if (removedCheck.getAsBoolean()) {
            throw new IllegalStateException("screen has been removed: " + screenId);
        }
    }
}
