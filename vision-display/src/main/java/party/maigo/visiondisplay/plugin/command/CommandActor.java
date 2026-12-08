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

package party.maigo.visiondisplay.plugin.command;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.plugin.message.Reply;

/** Snapshot of the sender invoking a command, decoupling command logic from Bukkit sender types. */
record CommandActor(
        @Nullable UUID playerId,
        Predicate<String> permissionCheck,
        Supplier<Optional<TargetPlacement>> targetPlacement,
        Reply reply) {
    CommandActor {
        Objects.requireNonNull(permissionCheck, "permissionCheck");
        Objects.requireNonNull(targetPlacement, "targetPlacement");
        Objects.requireNonNull(reply, "reply");
    }

    static CommandActor console(Predicate<String> permissionCheck, Reply reply) {
        return new CommandActor(null, permissionCheck, Optional::empty, reply);
    }

    static CommandActor player(
            UUID playerId,
            Predicate<String> permissionCheck,
            Supplier<Optional<TargetPlacement>> targetPlacement,
            Reply reply) {
        return new CommandActor(Objects.requireNonNull(playerId, "playerId"), permissionCheck, targetPlacement, reply);
    }

    boolean isPlayer() {
        return playerId != null;
    }

    boolean hasPermission(String permission) {
        return permissionCheck.test(permission) || permissionCheck.test(VisionDisplayCommand.ADMIN_PERMISSION);
    }
}
