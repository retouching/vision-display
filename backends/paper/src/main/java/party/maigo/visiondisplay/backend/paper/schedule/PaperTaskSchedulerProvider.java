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

package party.maigo.visiondisplay.backend.paper.schedule;

import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.backend.bukkit.bootstrap.TaskSchedulerProvider;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;

/**
 * {@link TaskSchedulerProvider} discovered through {@link java.util.ServiceLoader} on Paper, Leaf and Folia servers
 * (L5).
 */
public final class PaperTaskSchedulerProvider implements TaskSchedulerProvider {
    /** Creates the provider. Invoked by {@link java.util.ServiceLoader}. */
    public PaperTaskSchedulerProvider() {}

    @Override
    public TaskScheduler create(Plugin plugin, System.Logger logger) {
        return new RegionTaskScheduler(plugin, logger);
    }
}
