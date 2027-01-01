package com.cookly.notification.architecture;

import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.notification.service.NotificationPersistenceServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Static source and reflection boundary tests enforcing bidirectional modular isolation
 * for {@code com.cookly.notification} ({@code OPD-09} / {@code ADR-043}):
 * {@code notification} communicates with business domains strictly through
 * {@link CooklyNotificationEvent} inside {@code com.cookly.common.event}.
 */
class NotificationModuleBoundaryArchitectureTest {

    private static final Path NOTIFICATION_MAIN_ROOT = Path.of("src", "main", "java", "com", "cookly", "notification");
    private static final Path MAIN_JAVA_ROOT = Path.of("src", "main", "java", "com", "cookly");
    private static final Pattern IMPORT_PATTERN = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+);\\s*$");

    @Test
    void notificationModuleMustNeverImportBusinessFeatureOrUserDomainPackages() throws IOException {
        assertThat(Files.isDirectory(NOTIFICATION_MAIN_ROOT)).isTrue();

        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(NOTIFICATION_MAIN_ROOT)) {
            List<Path> javaFiles = paths.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            assertThat(javaFiles).isNotEmpty();

            for (Path javaFile : javaFiles) {
                for (String imported : extractImports(javaFile)) {
                    if (imported.startsWith("com.cookly.user.")
                            || imported.startsWith("com.cookly.recipe.")
                            || imported.startsWith("com.cookly.category.")
                            || imported.startsWith("com.cookly.ingredient.")
                            || imported.startsWith("com.cookly.interaction.")
                            || imported.startsWith("com.cookly.community.")
                            || imported.startsWith("com.cookly.moderation.")
                            || imported.startsWith("com.cookly.planner.")
                            || imported.startsWith("com.cookly.media.")
                            || imported.startsWith("com.cookly.recipeimport.")
                            || imported.startsWith("com.cookly.admin.")
                            || imported.startsWith("com.cookly.auth.entity.")
                            || imported.startsWith("com.cookly.auth.repository.")
                            || imported.startsWith("com.cookly.auth.service.")
                            || imported.startsWith("com.cookly.auth.controller.")) {
                        violations.add(NOTIFICATION_MAIN_ROOT.relativize(javaFile) + " -> " + imported);
                    }
                }
            }
        }

        assertThat(violations)
                .as("com.cookly.notification must remain decoupled from all domain modules and auth internals")
                .isEmpty();
    }

    @Test
    void nonNotificationModulesMustNeverDirectlyImportNotificationModuleTypes() throws IOException {
        assertThat(Files.isDirectory(MAIN_JAVA_ROOT)).isTrue();

        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(MAIN_JAVA_ROOT)) {
            List<Path> javaFiles = paths
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.startsWith(NOTIFICATION_MAIN_ROOT))
                    .filter(p -> !p.endsWith("NotificationConfig.java"))
                    .sorted()
                    .toList();

            for (Path javaFile : javaFiles) {
                for (String imported : extractImports(javaFile)) {
                    if (imported.startsWith("com.cookly.notification.")) {
                        violations.add(MAIN_JAVA_ROOT.relativize(javaFile) + " -> " + imported);
                    }
                }
            }
        }

        assertThat(violations)
                .as("Business modules must publish CooklyNotificationEvent rather than depending directly on com.cookly.notification")
                .isEmpty();
    }

    @Test
    void notificationListenerMustEnforceMandatoryTransactionPropagation() throws NoSuchMethodException {
        Method listenerMethod = NotificationPersistenceServiceImpl.class
                .getMethod("onNotificationEvent", CooklyNotificationEvent.class);

        EventListener eventListener = listenerMethod.getAnnotation(EventListener.class);
        Transactional transactional = listenerMethod.getAnnotation(Transactional.class);

        assertThat(eventListener).isNotNull();
        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.MANDATORY);
    }

    private static List<String> extractImports(Path javaFile) throws IOException {
        List<String> imports = new ArrayList<>();
        for (String line : Files.readAllLines(javaFile, StandardCharsets.UTF_8)) {
            Matcher matcher = IMPORT_PATTERN.matcher(line);
            if (matcher.matches()) {
                imports.add(matcher.group(1));
            }
        }
        return imports;
    }
}
