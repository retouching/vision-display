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
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

/**
 * Factory building {@link Reply} handles routed through {@link TaskScheduler} so asynchronous command completions
 * always answer on the thread owning the sender (L5, P2).
 */
public final class Replies {
    private final TaskScheduler scheduler;
    private final Function<UUID, @Nullable Player> playerLookup;
    private final Supplier<CommandSender> consoleSupplier;

    /**
     * Creates a reply factory.
     *
     * @param scheduler the server task scheduler
     * @param playerLookup resolves an online player by unique id on the player's owning thread
     * @param consoleSupplier supplies the server console sender on the global thread
     */
    public Replies(
            TaskScheduler scheduler,
            Function<UUID, @Nullable Player> playerLookup,
            Supplier<CommandSender> consoleSupplier) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.playerLookup = Objects.requireNonNull(playerLookup, "playerLookup");
        this.consoleSupplier = Objects.requireNonNull(consoleSupplier, "consoleSupplier");
    }

    /**
     * Returns a {@link Reply} bound to the sender's identity without retaining {@code sender}.
     *
     * @param sender the command sender
     * @return a thread-safe reply handle
     */
    public Reply to(CommandSender sender) {
        Objects.requireNonNull(sender, "sender");

        if (sender instanceof Player player) {
            UUID playerId = player.getUniqueId();
            return new Reply(message -> scheduler.runForPlayer(playerId, () -> {
                Player online = playerLookup.apply(playerId);
                if (online != null) {
                    online.sendMessage(message);
                }
            }));
        }

        return new Reply(
                message -> scheduler.runGlobal(() -> consoleSupplier.get().sendMessage(message)));
    }
}
