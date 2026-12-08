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

package party.maigo.visiondisplay.api.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaPackage;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.http.HttpClient;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Vector;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.regex.Pattern;

/**
 * Shared ArchUnit rules enforced across all modules of Vision Display.
 *
 * <p>Every rule ends with {@code allowEmptyShould(true)} so modules without classes still pass without disabling
 * {@code failOnEmptyShould} globally.
 */
public final class LayoutRules {
    private static final String PROJECT_PACKAGE_PREFIX = "party.maigo.visiondisplay.";

    private static final String[] SERVER_INTERNAL_PACKAGES = {
        "net.minecraft..", "org.bukkit.craftbukkit..", "java.lang.reflect..", "sun..", "jdk.internal.."
    };

    private static final String NETTY_PACKAGE = "io.netty..";

    private static final String NETTY_CHANNEL_HANDLER = "io.netty.channel.ChannelHandler";

    private static final String ADVENTURE_PACKAGE = "net.kyori..";

    private static final String[] DRAWER_PACKAGES = {
        "..util..",
        "..utils..",
        "..common..",
        "..helper..",
        "..helpers..",
        "..impl..",
        "..model..",
        "..models..",
        "..manager..",
        "..managers.."
    };

    private static final Class<?>[] ALWAYS_BANNED_JDK_TYPES = {
        Date.class,
        Calendar.class,
        ThreadLocal.class,
        ObjectInputStream.class,
        ObjectOutputStream.class,
        Vector.class,
        Hashtable.class,
        StringBuffer.class
    };

    private static final Class<?>[] ALL_BANNED_JDK_TYPES = {
        File.class,
        Date.class,
        Calendar.class,
        ThreadLocal.class,
        ObjectInputStream.class,
        ObjectOutputStream.class,
        Vector.class,
        Hashtable.class,
        StringBuffer.class
    };

    /** L6: forbids server internals, reflection, internal JDK packages and Netty. */
    public static final ArchRule SERVER_INTERNALS = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "net.minecraft..",
                    "org.bukkit.craftbukkit..",
                    "java.lang.reflect..",
                    "sun..",
                    "jdk.internal..",
                    NETTY_PACKAGE)
            .allowEmptyShould(true);

    /** L6: forbids server internals, reflection, internal JDK packages and Netty channel handlers. */
    public static final ArchRule SERVER_INTERNALS_WITHOUT_NETTY = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(SERVER_INTERNAL_PACKAGES)
            .orShould()
            .dependOnClassesThat()
            .haveFullyQualifiedName(NETTY_CHANNEL_HANDLER)
            .allowEmptyShould(true);

    /** Forbids any dependency on Adventure ({@code net.kyori..}). */
    public static final ArchRule NO_ADVENTURE = noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAPackage(ADVENTURE_PACKAGE)
            .allowEmptyShould(true);

    /** L9: forbids catch-all drawer packages such as {@code util}, {@code impl} or {@code manager}. */
    public static final ArchRule NO_DRAWER_PACKAGE =
            noClasses().should().resideInAnyPackage(DRAWER_PACKAGES).allowEmptyShould(true);

    /** L11: forbids mutable static fields. */
    public static final ArchRule STATIC_FIELDS_ARE_FINAL = fields().that()
            .areStatic()
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should()
            .beFinal()
            .allowEmptyShould(true);

    /** L12: forbids pattern-based type names ({@code *Impl}, {@code I*}, {@code Abstract*}, {@code *Utils}, {@code *Helper}, {@code *Manager}, {@code *Data}). */
    public static final ArchRule NO_PATTERN_NAME = noClasses()
            .should()
            .haveNameMatching(".*(\\.|\\$)(.*Impl|I[A-Z][^.$]*|Abstract[^.$]*|.*Utils|.*Helper|.*Manager|.*Data)")
            .allowEmptyShould(true);

    /** Enforces that concrete classes are {@code final}. */
    public static final ArchRule CLASSES_ARE_FINAL = classes()
            .that()
            .areNotInterfaces()
            .and()
            .areNotEnums()
            .and()
            .areNotRecords()
            .and()
            .areNotAnnotations()
            .and()
            .doNotHaveModifier(JavaModifier.ABSTRACT)
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should()
            .haveModifier(JavaModifier.FINAL)
            .allowEmptyShould(true);

    /** Enforces that instance fields are {@code private}. */
    public static final ArchRule FIELDS_ARE_PRIVATE = fields().that()
            .areNotStatic()
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should()
            .bePrivate()
            .allowEmptyShould(true);

    /** Forbids legacy JDK types ({@code File}, {@code Date}, {@code Calendar}, {@code ThreadLocal}, Java serialization, {@code Vector}, {@code Hashtable}, {@code StringBuffer}). */
    public static final ArchRule BANNED_JDK_TYPES = noClasses()
            .should()
            .dependOnClassesThat()
            .belongToAnyOf(ALL_BANNED_JDK_TYPES)
            .allowEmptyShould(true);

    /** Forbids legacy JDK types other than {@code java.io.File}, paired with {@link #fileOnlyIn(String)}. */
    public static final ArchRule BANNED_JDK_TYPES_WITHOUT_FILE = noClasses()
            .should()
            .dependOnClassesThat()
            .belongToAnyOf(ALWAYS_BANNED_JDK_TYPES)
            .allowEmptyShould(true);

    /** Forbids {@code get}-prefixed accessors other than inherited methods and Bukkit's {@code getHandlerList()}. */
    public static final ArchRule NO_GET_PREFIX = methods()
            .that()
            .haveNameMatching("get[A-Z].*")
            .and()
            .doNotHaveName("getHandlerList")
            .should(overrideExternalSupertypeMethod())
            .allowEmptyShould(true);

    /** P7: forbids {@code synchronized} methods. */
    public static final ArchRule NO_SYNCHRONIZED_METHOD =
            methods().should().notHaveModifier(JavaModifier.SYNCHRONIZED).allowEmptyShould(true);

    /** L6: forbids {@code Class.forName} outside the bootstrap. */
    public static final ArchRule NO_CLASS_FOR_NAME = noClasses()
            .should()
            .callMethodWhere(JavaCall.Predicates.target(
                    AccessTarget.Predicates.declaredIn(Class.class).and(HasName.Predicates.name("forName"))))
            .allowEmptyShould(true);

    /** L7 and S10: forbids {@code ProcessBuilder}, {@code Process} and {@code Runtime.exec} outside {@code cli}. */
    public static final ArchRule NO_PROCESS_API = noClasses()
            .should()
            .dependOnClassesThat()
            .belongToAnyOf(ProcessBuilder.class, Process.class)
            .orShould()
            .callMethodWhere(JavaCall.Predicates.target(
                    AccessTarget.Predicates.declaredIn(Runtime.class).and(HasName.Predicates.name("exec"))))
            .allowEmptyShould(true);

    /** P1: forbids {@code CompletableFuture.join()}, unbounded {@code Future.get()} and {@code Thread.sleep}. */
    public static final ArchRule NO_BLOCKING_CALLS = noClasses()
            .should()
            .callMethod(CompletableFuture.class, "join")
            .orShould()
            .callMethod(CompletableFuture.class, "get")
            .orShould()
            .callMethod(Future.class, "get")
            .orShould()
            .callMethodWhere(JavaCall.Predicates.target(
                    AccessTarget.Predicates.declaredIn(Thread.class).and(HasName.Predicates.name("sleep"))))
            .allowEmptyShould(true);

    /** P4: forbids unbounded {@code Executors} factories and {@code CallerRunsPolicy}. */
    public static final ArchRule NO_UNBOUNDED_EXECUTORS = noClasses()
            .should()
            .callMethodWhere(JavaCall.Predicates.target(AccessTarget.Predicates.declaredIn(Executors.class)
                    .and(HasName.Predicates.nameMatching(
                            "newFixedThreadPool|newCachedThreadPool|newSingleThreadExecutor|newScheduledThreadPool"))))
            .orShould()
            .dependOnClassesThat()
            .belongToAnyOf(ThreadPoolExecutor.CallerRunsPolicy.class)
            .allowEmptyShould(true);

    /** P8: forbids {@code ExecutorService.close()}, {@code HttpClient.close()} and {@code Thread.startVirtualThread}. */
    public static final ArchRule NO_UNBOUNDED_CLOSE_OR_UNNAMED_VIRTUAL_THREADS = noClasses()
            .should()
            .callMethod(ExecutorService.class, "close")
            .orShould()
            .callMethod(HttpClient.class, "close")
            .orShould()
            .callMethod(Thread.class, "startVirtualThread", Runnable.class)
            .allowEmptyShould(true);

    private LayoutRules() {}

    /**
     * Returns the rule checking that every package in the imported classes is annotated with {@code @NullMarked} and,
     * outside {@code api}, with {@code @ApiStatus.Internal}.
     *
     * @param requireInternal {@code true} for every module other than {@code api}
     * @return the architecture rule
     */
    public static ArchRule packagesAreMarked(boolean requireInternal) {
        return classes().should(resideInMarkedPackage(requireInternal)).allowEmptyShould(true);
    }

    /**
     * Returns the rule checking that sub-packages under {@code rootPackage} have no dependency cycles.
     *
     * @param rootPackage the root package of the module
     * @return the architecture rule
     */
    public static ArchRule freeOfCycles(String rootPackage) {
        return slices().matching(rootPackage + ".(*)..")
                .should()
                .beFreeOfCycles()
                .allowEmptyShould(true);
    }

    /**
     * Returns the rule forbidding {@code io.netty..} outside one named transport class.
     *
     * @param transportSimpleName the simple name of the transport class
     * @return the architecture rule
     */
    public static ArchRule nettyOnlyIn(String transportSimpleName) {
        return noClasses()
                .that()
                .doNotHaveSimpleName(transportSimpleName)
                .should()
                .dependOnClassesThat()
                .resideInAPackage(NETTY_PACKAGE)
                .allowEmptyShould(true);
    }

    /**
     * Returns the L6 rule forbidding {@code Class.forName} outside one named bootstrap class.
     *
     * @param bootstrapSimpleName the simple name of the bootstrap class
     * @return the architecture rule
     */
    public static ArchRule noClassForNameExcept(String bootstrapSimpleName) {
        return noClasses()
                .that()
                .doNotHaveSimpleName(bootstrapSimpleName)
                .should()
                .callMethodWhere(JavaCall.Predicates.target(
                        AccessTarget.Predicates.declaredIn(Class.class).and(HasName.Predicates.name("forName"))))
                .allowEmptyShould(true);
    }

    /**
     * Returns the rule forbidding {@code java.io.File} outside one named plugin class.
     *
     * @param pluginSimpleName the simple name of the plugin class
     * @return the architecture rule
     */
    public static ArchRule fileOnlyIn(String pluginSimpleName) {
        return noClasses()
                .that()
                .doNotHaveSimpleName(pluginSimpleName)
                .should()
                .dependOnClassesThat()
                .belongToAnyOf(File.class)
                .allowEmptyShould(true);
    }

    /**
     * Returns the P3 kernel rule forbidding streams, functional interfaces, {@code Optional}, collections,
     * {@code String.format} and {@code System.Logger} in the given kernel packages.
     *
     * @param kernelPackages the package patterns of the kernels
     * @return the architecture rule
     */
    public static ArchRule kernelsAreAllocationFree(String... kernelPackages) {
        return noClasses()
                .that()
                .resideInAnyPackage(kernelPackages)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("java.util.stream..", "java.util.function..")
                .orShould()
                .dependOnClassesThat()
                .belongToAnyOf(Optional.class, Collection.class, List.class, Set.class, Map.class, System.Logger.class)
                .orShould()
                .callMethodWhere(JavaCall.Predicates.target(
                        AccessTarget.Predicates.declaredIn(String.class).and(HasName.Predicates.name("format"))))
                .allowEmptyShould(true);
    }

    /**
     * Returns the L10 rule checking that every {@code public} top-level class (other than exempted entry points or
     * Bukkit event listeners) is accessed from another package.
     *
     * @param exemptedSimpleNames simple names of entry-point classes invoked by the server or JVM
     * @return the architecture rule
     */
    public static ArchRule publicTypesAreUsedFromAnotherPackage(String... exemptedSimpleNames) {
        List<String> exempted = List.of(exemptedSimpleNames);

        return classes()
                .that()
                .arePublic()
                .and()
                .areTopLevelClasses()
                .should(beUsedFromAnotherPackageOrExempted(exempted))
                .allowEmptyShould(true);
    }

    private static final String NULL_MARKED_ANNOTATION = "org.jspecify.annotations.NullMarked";

    private static final String INTERNAL_ANNOTATION = "org.jetbrains.annotations.ApiStatus$Internal";

    private static final Pattern TEST_FIXTURES_LOCATION =
            Pattern.compile(".*([/\\\\]testFixtures[/\\\\]|-test-fixtures\\.jar).*");

    /** Import option excluding Gradle {@code testFixtures} classes and jars from architecture scans. */
    public static final class DoNotIncludeTestFixtures implements ImportOption {
        /** Creates the import option. */
        public DoNotIncludeTestFixtures() {}

        @Override
        public boolean includes(Location location) {
            return !location.matches(TEST_FIXTURES_LOCATION);
        }
    }

    private static ArchCondition<JavaClass> resideInMarkedPackage(boolean requireInternal) {
        String description = requireInternal
                ? "reside in a package annotated with @NullMarked and @ApiStatus.Internal"
                : "reside in a package annotated with @NullMarked";

        return new ArchCondition<>(description) {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                if ("package-info".equals(item.getSimpleName())) {
                    return;
                }

                JavaPackage pkg = item.getPackage();
                boolean hasNullMarked = pkg.isAnnotatedWith(NULL_MARKED_ANNOTATION);
                boolean hasInternal = !requireInternal || pkg.isAnnotatedWith(INTERNAL_ANNOTATION);

                if (!hasNullMarked || !hasInternal) {
                    events.add(SimpleConditionEvent.violated(
                            item,
                            item.getName() + " resides in package " + pkg.getName() + " missing required annotations"));
                }
            }
        };
    }

    private static ArchCondition<JavaMethod> overrideExternalSupertypeMethod() {
        return new ArchCondition<>("override a method declared outside the project") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                if (overridesExternalMethod(method)) {
                    return;
                }

                events.add(SimpleConditionEvent.violated(
                        method, method.getFullName() + " uses a 'get' prefix not imposed by an external supertype"));
            }
        };
    }

    private static boolean overridesExternalMethod(JavaMethod method) {
        JavaClass owner = method.getOwner();
        List<JavaClass> parameterTypes = method.getRawParameterTypes();

        for (JavaClass supertype : owner.getAllRawSuperclasses()) {
            if (isExternal(supertype) && declaresMatchingMethod(supertype, method.getName(), parameterTypes)) {
                return true;
            }
        }

        for (JavaClass iface : owner.getAllRawInterfaces()) {
            if (isExternal(iface) && declaresMatchingMethod(iface, method.getName(), parameterTypes)) {
                return true;
            }
        }

        return false;
    }

    private static boolean isExternal(JavaClass type) {
        return !type.getPackageName().startsWith(PROJECT_PACKAGE_PREFIX);
    }

    private static boolean declaresMatchingMethod(JavaClass type, String name, List<JavaClass> parameterTypes) {
        for (JavaMethod candidate : type.getMethods()) {
            if (candidate.getName().equals(name)
                    && candidate.getRawParameterTypes().equals(parameterTypes)) {
                return true;
            }
        }

        return false;
    }

    private static ArchCondition<JavaClass> beUsedFromAnotherPackageOrExempted(List<String> exempted) {
        return new ArchCondition<>("be accessed from another package") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                if (exempted.contains(item.getSimpleName()) || isBukkitListener(item)) {
                    return;
                }

                String ownerPackage = item.getPackageName();
                boolean usedExternally = item.getDirectDependenciesToSelf().stream()
                        .anyMatch(dep -> !dep.getOriginClass().getPackageName().equals(ownerPackage));

                if (!usedExternally) {
                    events.add(SimpleConditionEvent.violated(
                            item, item.getName() + " is public but not accessed from another package"));
                }
            }
        };
    }

    private static boolean isBukkitListener(JavaClass item) {
        return item.getAllRawInterfaces().stream()
                .anyMatch(iface -> "org.bukkit.event.Listener".equals(iface.getFullName()));
    }
}
