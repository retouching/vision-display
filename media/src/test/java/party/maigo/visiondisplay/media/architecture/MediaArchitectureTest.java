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

package party.maigo.visiondisplay.media.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import javax.imageio.ImageIO;
import javax.imageio.spi.IIORegistry;
import party.maigo.visiondisplay.api.architecture.LayoutRules;

@AnalyzeClasses(
        packages = MediaArchitectureTest.ROOT_PACKAGE,
        importOptions = {ImportOption.DoNotIncludeTests.class, LayoutRules.DoNotIncludeTestFixtures.class})
final class MediaArchitectureTest {
    static final String ROOT_PACKAGE = "party.maigo.visiondisplay.media";
    private static final String QUANTIZE_PACKAGE = ROOT_PACKAGE + ".quantize..";
    private static final String DITHER_PACKAGE = ROOT_PACKAGE + ".dither..";
    private static final String SCALE_PACKAGE = ROOT_PACKAGE + ".scale..";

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
    static final ArchRule KERNELS_ARE_ALLOCATION_FREE =
            LayoutRules.kernelsAreAllocationFree(QUANTIZE_PACKAGE, DITHER_PACKAGE, SCALE_PACKAGE);

    @ArchTest
    static final ArchRule BOUNDED_HTTP_DOWNLOADS = noClasses()
            .should()
            .callMethodWhere(
                    JavaCall.Predicates.target(AccessTarget.Predicates.declaredIn(HttpResponse.BodyHandlers.class)
                            .and(HasName.Predicates.nameMatching("ofByteArray|ofString|ofInputStream"))))
            .orShould()
            .callMethod(HttpClient.class, "newHttpClient")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule SAFE_IMAGE_DECODING = noClasses()
            .should()
            .callMethodWhere(JavaCall.Predicates.target(AccessTarget.Predicates.declaredIn(ImageIO.class)
                    .and(HasName.Predicates.nameMatching(
                            "read|getImageReaders|createImageInputStream|setUseCache|scanForPlugins"))))
            .orShould()
            .dependOnClassesThat()
            .belongToAnyOf(IIORegistry.class)
            .allowEmptyShould(true);
}
