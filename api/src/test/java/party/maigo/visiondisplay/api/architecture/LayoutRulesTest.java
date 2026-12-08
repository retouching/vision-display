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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.time.DayOfWeek;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

final class LayoutRulesTest {
    private static final ClassFileImporter IMPORTER = new ClassFileImporter();

    @Test
    void rejectsNonFinalClass() {
        JavaClasses classes = IMPORTER.importClasses(OpenClass.class);

        assertThatThrownBy(() -> LayoutRules.CLASSES_ARE_FINAL.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void allowsSyntheticSwitchMapClass() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(location ->
                        location.contains("LayoutRulesTest$1.class") || location.contains("EnumSwitchSample.class"))
                .importPackages("party.maigo.visiondisplay.api.architecture");

        assertThat(classes).anySatisfy(type -> assertThat(type.getModifiers()).contains(JavaModifier.SYNTHETIC));
        assertThatCode(() -> LayoutRules.CLASSES_ARE_FINAL.check(classes)).doesNotThrowAnyException();
    }

    @Test
    void rejectsNonPrivateInstanceField() {
        JavaClasses classes = IMPORTER.importClasses(ExposedField.class);

        assertThatThrownBy(() -> LayoutRules.FIELDS_ARE_PRIVATE.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsSynchronizedMethod() {
        JavaClasses classes = IMPORTER.importClasses(SynchronizedSample.class);

        assertThatThrownBy(() -> LayoutRules.NO_SYNCHRONIZED_METHOD.check(classes))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsPatternName() {
        JavaClasses classes = IMPORTER.importClasses(SampleImpl.class);

        assertThatThrownBy(() -> LayoutRules.NO_PATTERN_NAME.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsGetPrefixedAccessor() {
        JavaClasses classes = IMPORTER.importClasses(GetAccessorSample.class);

        assertThatThrownBy(() -> LayoutRules.NO_GET_PREFIX.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void allowsExternalOverrideWithGetPrefix() {
        JavaClasses classes = IMPORTER.importClasses(ExternalOverrideSample.class);

        assertThatCode(() -> LayoutRules.NO_GET_PREFIX.check(classes)).doesNotThrowAnyException();
    }

    @Test
    void rejectsBannedJdkType() {
        JavaClasses classes = IMPORTER.importClasses(LegacyThreadLocalUser.class);

        assertThatThrownBy(() -> LayoutRules.BANNED_JDK_TYPES.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsReflectionInServerInternals() {
        JavaClasses classes = IMPORTER.importClasses(ReflectionUser.class);

        assertThatThrownBy(() -> LayoutRules.SERVER_INTERNALS.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsClassForName() {
        JavaClasses classes = IMPORTER.importClasses(ClassForNameUser.class);

        assertThatThrownBy(() -> LayoutRules.NO_CLASS_FOR_NAME.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsProcessApi() {
        JavaClasses classes = IMPORTER.importClasses(ProcessUser.class);

        assertThatThrownBy(() -> LayoutRules.NO_PROCESS_API.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsBlockingCompletableFutureJoin() {
        JavaClasses classes = IMPORTER.importClasses(BlockingJoinUser.class);

        assertThatThrownBy(() -> LayoutRules.NO_BLOCKING_CALLS.check(classes)).isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsUnboundedExecutorFactory() {
        JavaClasses classes = IMPORTER.importClasses(UnboundedExecutorUser.class);

        assertThatThrownBy(() -> LayoutRules.NO_UNBOUNDED_EXECUTORS.check(classes))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void rejectsUnnamedVirtualThreadStart() {
        JavaClasses classes = IMPORTER.importClasses(VirtualThreadStarter.class);

        assertThatThrownBy(() -> LayoutRules.NO_UNBOUNDED_CLOSE_OR_UNNAMED_VIRTUAL_THREADS.check(classes))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void acceptsCleanMarkedFixturePackage() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("party.maigo.visiondisplay.api.architecture");

        assertThatCode(() -> LayoutRules.packagesAreMarked(true).check(classes)).doesNotThrowAnyException();
    }

    @Test
    void rejectsClassInUnmarkedPackage() {
        JavaClasses classes = IMPORTER.importClasses(OpenClass.class);

        assertThatThrownBy(() -> LayoutRules.packagesAreMarked(true).check(classes))
                .isInstanceOf(AssertionError.class);
    }

    static class OpenClass {}

    static final class EnumSwitchSample {
        int dayCode(DayOfWeek day) {
            return switch (day) {
                case MONDAY -> 1;
                case TUESDAY -> 2;
                case WEDNESDAY -> 3;
                case THURSDAY -> 4;
                case FRIDAY -> 5;
                case SATURDAY -> 6;
                case SUNDAY -> 7;
            };
        }
    }

    static final class ExposedField {
        final int value;

        ExposedField(int value) {
            this.value = value;
        }
    }

    static final class SynchronizedSample {
        synchronized int value() {
            return 1;
        }
    }

    static final class SampleImpl {}

    static final class GetAccessorSample {
        int getValue() {
            return 1;
        }
    }

    static final class ExternalOverrideSample implements System.Logger {
        @Override
        public String getName() {
            return "sample";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String msg, Throwable thrown) {}

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String format, Object... params) {}
    }

    static final class LegacyThreadLocalUser {
        ThreadLocal<String> local() {
            return ThreadLocal.withInitial(() -> "sample");
        }
    }

    static final class ReflectionUser {
        Class<?> marker() {
            return Method.class;
        }
    }

    static final class ClassForNameUser {
        Class<?> lookup(String name) throws ClassNotFoundException {
            return Class.forName(name);
        }
    }

    static final class ProcessUser {
        ProcessBuilder builder() {
            return new ProcessBuilder("true");
        }
    }

    static final class BlockingJoinUser {
        String await(CompletableFuture<String> future) {
            return future.join();
        }
    }

    static final class UnboundedExecutorUser {
        ExecutorService pool() {
            return Executors.newFixedThreadPool(1);
        }
    }

    static final class VirtualThreadStarter {
        Thread launch(Runnable task) {
            return Thread.startVirtualThread(task);
        }
    }
}
