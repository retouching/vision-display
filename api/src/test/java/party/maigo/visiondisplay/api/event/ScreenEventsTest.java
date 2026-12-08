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

package party.maigo.visiondisplay.api.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.ScreenFacing;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.source.ContentSource;

final class ScreenEventsTest {
    private static final UUID WORLD = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final UUID PLAYER = UUID.fromString("abcdefab-1234-1234-1234-abcdefabcdef");

    @Test
    void constructsNonCancellableEventsWithoutAServer() {
        var failure = new SourceLoadException("image unreadable: broken");

        var remove = new ScreenRemoveEvent(true, "lobby");
        var enter = new ScreenViewerEnterEvent(true, "lobby", PLAYER);
        var leave = new ScreenViewerLeaveEvent(true, "lobby", PLAYER);
        var error = new ScreenSourceErrorEvent(true, "lobby", failure);
        var end = new PlaybackEndEvent(true, "lobby");

        assertThat(remove.isAsynchronous()).isTrue();
        assertThat(remove.screenId()).isEqualTo("lobby");
        assertThat(remove.getHandlers()).isSameAs(ScreenRemoveEvent.getHandlerList());

        assertThat(enter.screenId()).isEqualTo("lobby");
        assertThat(enter.viewer()).isEqualTo(PLAYER);
        assertThat(enter.getHandlers()).isSameAs(ScreenViewerEnterEvent.getHandlerList());

        assertThat(leave.screenId()).isEqualTo("lobby");
        assertThat(leave.viewer()).isEqualTo(PLAYER);
        assertThat(leave.getHandlers()).isSameAs(ScreenViewerLeaveEvent.getHandlerList());

        assertThat(error.screenId()).isEqualTo("lobby");
        assertThat(error.failure()).isSameAs(failure);
        assertThat(error.getHandlers()).isSameAs(ScreenSourceErrorEvent.getHandlerList());

        assertThat(end.screenId()).isEqualTo("lobby");
        assertThat(end.getHandlers()).isSameAs(PlaybackEndEvent.getHandlerList());
    }

    @Test
    void tracksCancellationOnScreenCreateAndSourceChangeEvents() {
        var geometry = new ScreenGeometry(WORLD, 0, 64, 0, ScreenFacing.NORTH, 2, 2);
        var source = ContentSource.image(Path.of("banner.png"));

        var create = new ScreenCreateEvent(false, "lobby", geometry);
        var globalChange = new ScreenSourceChangeEvent(false, "lobby", null, source);
        var playerClear = new ScreenSourceChangeEvent(true, "lobby", PLAYER, null);

        assertThat(create.isAsynchronous()).isFalse();
        assertThat(create.screenId()).isEqualTo("lobby");
        assertThat(create.geometry()).isEqualTo(geometry);
        assertThat(create.isCancelled()).isFalse();
        create.setCancelled(true);
        assertThat(create.isCancelled()).isTrue();
        assertThat(create.getHandlers()).isSameAs(ScreenCreateEvent.getHandlerList());

        assertThat(globalChange.player()).isEmpty();
        assertThat(globalChange.source()).contains(source);
        assertThat(globalChange.isCancelled()).isFalse();
        globalChange.setCancelled(true);
        assertThat(globalChange.isCancelled()).isTrue();
        assertThat(globalChange.getHandlers()).isSameAs(ScreenSourceChangeEvent.getHandlerList());

        assertThat(playerClear.isAsynchronous()).isTrue();
        assertThat(playerClear.player()).contains(PLAYER);
        assertThat(playerClear.source()).isEmpty();
    }
}
