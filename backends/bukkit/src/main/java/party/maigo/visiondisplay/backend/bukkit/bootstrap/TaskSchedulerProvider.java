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

package party.maigo.visiondisplay.backend.bukkit.bootstrap;

import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

/**
 * Service provider interface loaded via {@link java.util.ServiceLoader} by {@link BukkitBootstrap} when Paper/Folia
 * region schedulers are detected on the running server (L5).
 */
@FunctionalInterface
public interface TaskSchedulerProvider {
    /**
     * Creates a {@link TaskScheduler} bound to {@code plugin}.
     *
     * @param plugin the Vision Display plugin instance
     * @param logger the injected plugin logger
     * @return the server-specific task scheduler
     */
    TaskScheduler create(Plugin plugin, System.Logger logger);
}
