package com.cookly.media.architecture;

import com.cookly.media.controller.MediaController;
import com.cookly.media.service.MediaActorAuthorizationPort;
import com.cookly.media.service.MediaServiceImpl;
import com.cookly.user.service.UserMediaActorAuthorizationAdapter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Static source and reflection boundary tests enforcing Cookly modular monolith direction:
 * {@code user / recipe / category / ingredient / recipeimport -> media -> common}.
 */
class MediaModuleBoundaryArchitectureTest {

    private static final Path MEDIA_MAIN_ROOT = Path.of("src", "main", "java", "com", "cookly", "media");
    private static final Pattern IMPORT_PATTERN = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+);\\s*$");

    @Test
    void mediaModuleMustNeverImportUserDomainOrOtherFeatureModules() throws IOException {
        assertThat(Files.isDirectory(MEDIA_MAIN_ROOT)).isTrue();

        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(MEDIA_MAIN_ROOT)) {
            List<Path> javaFiles = paths.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            assertThat(javaFiles).isNotEmpty();

            for (Path javaFile : javaFiles) {
                List<String> lines = Files.readAllLines(javaFile, StandardCharsets.UTF_8);
                for (String line : lines) {
                    Matcher matcher = IMPORT_PATTERN.matcher(line);
                    if (!matcher.matches()) {
                        continue;
                    }
                    String imported = matcher.group(1);
                    if (imported.startsWith("com.cookly.user.")
                            || imported.equals("com.cookly.user")
                            || imported.startsWith("com.cookly.recipe.")
                            || imported.startsWith("com.cookly.category.")
                            || imported.startsWith("com.cookly.ingredient.")
                            || imported.startsWith("com.cookly.recipeimport.")
                            || imported.startsWith("com.cookly.auth.entity.")
                            || imported.startsWith("com.cookly.auth.repository.")
                            || imported.startsWith("com.cookly.auth.service.")
                            || imported.startsWith("com.cookly.auth.controller.")) {
                        violations.add(MEDIA_MAIN_ROOT.relativize(javaFile) + " -> " + imported);
                    }
                }
            }
        }

        assertThat(violations)
                .as("com.cookly.media must never import user, recipe, category, ingredient, recipeimport, or auth internal layers")
                .isEmpty();
    }

    @Test
    void mediaServiceAndControllerConstructorsMustUseMediaPortsRatherThanUserTypes() {
        for (Constructor<?> ctor : MediaServiceImpl.class.getConstructors()) {
            assertThat(Arrays.stream(ctor.getParameterTypes()).map(Class::getName).toList())
                    .noneMatch(name -> name.startsWith("com.cookly.user."))
                    .contains(MediaActorAuthorizationPort.class.getName());
        }
        for (Constructor<?> ctor : MediaController.class.getConstructors()) {
            assertThat(Arrays.stream(ctor.getParameterTypes()).map(Class::getName).toList())
                    .noneMatch(name -> name.startsWith("com.cookly.user."));
        }
        assertThat(MediaActorAuthorizationPort.class).isAssignableFrom(UserMediaActorAuthorizationAdapter.class);
    }
}
