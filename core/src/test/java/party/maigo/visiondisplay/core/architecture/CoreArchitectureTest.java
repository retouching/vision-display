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

package party.maigo.visiondisplay.core.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import party.maigo.visiondisplay.api.architecture.LayoutRules;

@AnalyzeClasses(
        packages = CoreArchitectureTest.ROOT_PACKAGE,
        importOptions = {ImportOption.DoNotIncludeTests.class, LayoutRules.DoNotIncludeTestFixtures.class})
final class CoreArchitectureTest {
    static final String ROOT_PACKAGE = "party.maigo.visiondisplay.core";
    private static final String TILE_PACKAGE = ROOT_PACKAGE + ".tile..";
    private static final String CANVAS_PACKAGE = ROOT_PACKAGE + ".canvas..";
    private static final String FORMAT_PACKAGE = ROOT_PACKAGE + ".format..";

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
    static final ArchRule BANNED_JDK_TYPES = LayoutRules.BANNED_JDK_TYPES;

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
    static final ArchRule NO_SERVER_TYPE = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "org.bukkit..",
                    "io.papermc..",
                    "com.github.retrooper..",
                    "io.github.retrooper..",
                    "party.maigo.visiondisplay.api.event..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule NO_AWT_IMAGEIO_OR_HTTP = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("java.awt..", "javax.imageio..", "java.net.http..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule KERNELS_ARE_ALLOCATION_FREE =
            LayoutRules.kernelsAreAllocationFree(TILE_PACKAGE, CANVAS_PACKAGE);

    @ArchTest
    static final ArchRule FORMAT_READS_IN_BOUNDED_MEMORY = noClasses()
            .that()
            .resideInAPackage(FORMAT_PACKAGE)
            .should()
            .callMethodWhere(JavaCall.Predicates.target(
                    AccessTarget.Predicates.declaredIn(FileChannel.class).and(HasName.Predicates.name("map"))))
            .orShould()
            .callMethodWhere(JavaCall.Predicates.target(
                    AccessTarget.Predicates.declaredIn(Files.class).and(HasName.Predicates.name("readAllBytes"))))
            .allowEmptyShould(true);
}
