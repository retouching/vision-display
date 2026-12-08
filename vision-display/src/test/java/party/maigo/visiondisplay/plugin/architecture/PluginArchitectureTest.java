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

package party.maigo.visiondisplay.plugin.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import party.maigo.visiondisplay.api.architecture.LayoutRules;

@AnalyzeClasses(
        packages = PluginArchitectureTest.ROOT_PACKAGE,
        importOptions = {ImportOption.DoNotIncludeTests.class, LayoutRules.DoNotIncludeTestFixtures.class})
final class PluginArchitectureTest {
    static final String ROOT_PACKAGE = "party.maigo.visiondisplay.plugin";
    private static final String COMMAND_PACKAGE = ROOT_PACKAGE + ".command..";
    private static final String PLUGIN_CLASS = "VisionDisplayPlugin";

    @ArchTest
    static final ArchRule SERVER_INTERNALS = LayoutRules.SERVER_INTERNALS;

    @ArchTest
    static final ArchRule NO_ADVENTURE = LayoutRules.NO_ADVENTURE;

    @ArchTest
    static final ArchRule PACKAGES_ARE_MARKED = LayoutRules.packagesAreMarked(true);

    @ArchTest
    static final ArchRule NO_DRAWER_PACKAGE = LayoutRules.NO_DRAWER_PACKAGE;

    @ArchTest
    static final ArchRule FREE_OF_CYCLES = LayoutRules.freeOfCycles(ROOT_PACKAGE);

    @ArchTest
    static final ArchRule STATIC_FIELDS_ARE_FINAL = LayoutRules.STATIC_FIELDS_ARE_FINAL;

    @ArchTest
    static final ArchRule NO_PATTERN_NAME = LayoutRules.NO_PATTERN_NAME;

    @ArchTest
    static final ArchRule CLASSES_ARE_FINAL = LayoutRules.CLASSES_ARE_FINAL;

    @ArchTest
    static final ArchRule FIELDS_ARE_PRIVATE = LayoutRules.FIELDS_ARE_PRIVATE;

    @ArchTest
    static final ArchRule BANNED_JDK_TYPES = LayoutRules.BANNED_JDK_TYPES_WITHOUT_FILE;

    @ArchTest
    static final ArchRule FILE_ONLY_IN_PLUGIN_CLASS = LayoutRules.fileOnlyIn(PLUGIN_CLASS);

    @ArchTest
    static final ArchRule NO_GET_PREFIX = LayoutRules.NO_GET_PREFIX;

    @ArchTest
    static final ArchRule NO_SYNCHRONIZED_METHOD = LayoutRules.NO_SYNCHRONIZED_METHOD;

    @ArchTest
    static final ArchRule NO_CLASS_FOR_NAME = LayoutRules.NO_CLASS_FOR_NAME;

    @ArchTest
    static final ArchRule NO_PROCESS_API = LayoutRules.NO_PROCESS_API;

    @ArchTest
    static final ArchRule NO_BLOCKING_CALLS = LayoutRules.NO_BLOCKING_CALLS;

    @ArchTest
    static final ArchRule NO_UNBOUNDED_EXECUTORS = LayoutRules.NO_UNBOUNDED_EXECUTORS;

    @ArchTest
    static final ArchRule NO_UNBOUNDED_CLOSE_OR_UNNAMED_VIRTUAL_THREADS =
            LayoutRules.NO_UNBOUNDED_CLOSE_OR_UNNAMED_VIRTUAL_THREADS;

    @ArchTest
    static final ArchRule COMMANDS_REACH_THE_ENGINE_THROUGH_THE_API = noClasses()
            .that()
            .resideInAPackage(COMMAND_PACKAGE)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "party.maigo.visiondisplay.core..",
                    "party.maigo.visiondisplay.media..",
                    "party.maigo.visiondisplay.backend..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule BUKKIT_SCHEDULER_HAS_ONE_USER = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAPackage("org.bukkit.scheduler..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule NO_PLAYER_MOVE_EVENT = noClasses()
            .should()
            .dependOnClassesThat()
            .haveFullyQualifiedName("org.bukkit.event.player.PlayerMoveEvent")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule PUBLIC_TYPES_ARE_USED_FROM_ANOTHER_PACKAGE =
            LayoutRules.publicTypesAreUsedFromAnotherPackage(PLUGIN_CLASS);
}
