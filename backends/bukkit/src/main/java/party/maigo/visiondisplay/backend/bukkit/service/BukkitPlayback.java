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
import party.maigo.visiondisplay.core.engine.PlaybackSnapshot;

/** Package-private {@link Playback} controller delegating live state and controls to {@link Engine}. */
final class BukkitPlayback implements Playback {
    private final String screenId;
    private final Engine engine;
    private final BooleanSupplier removedCheck;

    BukkitPlayback(String screenId, Engine engine, BooleanSupplier removedCheck) {
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.removedCheck = Objects.requireNonNull(removedCheck, "removedCheck");
    }

    @Override
    public PlaybackState state() {
        return snapshot().state();
    }

    @Override
    public Duration position() {
        return snapshot().position();
    }

    @Override
    public Duration duration() {
        return snapshot().duration();
    }

    @Override
    public boolean isLooping() {
        return snapshot().looping();
    }

    @Override
    public void play() {
        requireActive();
        engine.setPlaybackState(screenId, PlaybackState.PLAYING);
    }

    @Override
    public void pause() {
        requireActive();
        engine.setPlaybackState(screenId, PlaybackState.PAUSED);
    }

    @Override
    public void seek(Duration target) {
        Objects.requireNonNull(target, "position");
        if (target.isNegative()) {
            throw new IllegalArgumentException("position must not be negative: " + target);
        }

        requireActive();
        engine.seek(screenId, target.toNanos());
    }

    @Override
    public void setLooping(boolean looping) {
        requireActive();
        engine.setLooping(screenId, looping);
    }

    private PlaybackSnapshot snapshot() {
        if (removedCheck.getAsBoolean()) {
            return PlaybackSnapshot.STOPPED;
        }

        return engine.playbackSnapshot(screenId);
    }

    private void requireActive() {
        if (removedCheck.getAsBoolean()) {
            throw new IllegalStateException("screen has been removed: " + screenId);
        }
    }
}
