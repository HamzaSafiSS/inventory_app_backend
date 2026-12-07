package com.company.inventory;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces Modular Monolith package boundaries, layer separation, and module encapsulation
 * rules without external bytecode-scanning dependencies.
 */
class ModularMonolithArchitectureTest {

    private static final String BASE_PACKAGE = "com.company.inventory";
    private static final Set<String> VALID_LAYERS = Set.of("api", "application", "domain", "infrastructure");
    private static final Set<String> COMMON_ALLOWED_SUBPACKAGES = Set.of(
            "api", "application", "config", "domain", "exception", "infrastructure", "web"
    );
    private static final Pattern IMPORT_PATTERN =
            Pattern.compile("^import\\s+(?:static\\s+)?(com\\.company\\.inventory\\.([a-z]+)\\.([^;]+));", Pattern.MULTILINE);

    @Test
    void enforcesModuleLayeringAndEncapsulationRules() throws IOException {
        Path root = Path.of("src/main/java/com/company/inventory");
        assertThat(root).exists();

        List<String> violations = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> javaFiles = paths.filter(p -> p.toString().endsWith(".java")).toList();
            assertThat(javaFiles).isNotEmpty();

            for (Path file : javaFiles) {
                Path relative = root.relativize(file);
                if (relative.getNameCount() == 1) {
                    continue; // InventoryApplication.java at root
                }
                String sourceModule = relative.getName(0).toString();
                String fileName = file.getFileName().toString();
                if ("package-info.java".equals(fileName)) {
                    continue;
                }

                String sourceLayer = relative.getNameCount() >= 2 ? relative.getName(1).toString() : "";
                if ("common".equals(sourceModule)) {
                    if (!COMMON_ALLOWED_SUBPACKAGES.contains(sourceLayer)) {
                        violations.add(relative + ": invalid common subpackage '" + sourceLayer + "'");
                    }
                } else if (!VALID_LAYERS.contains(sourceLayer)) {
                    violations.add(relative + ": module classes must live under api/application/domain/infrastructure");
                }

                String content = Files.readString(file);
                Matcher matcher = IMPORT_PATTERN.matcher(content);
                while (matcher.find()) {
                    String targetModule = matcher.group(2);
                    String remainder = matcher.group(3);
                    String targetLayer = remainder.contains(".")
                            ? remainder.substring(0, remainder.indexOf('.'))
                            : remainder;

                    if ("common".equals(sourceModule) && !"common".equals(targetModule)) {
                        violations.add(relative + ": common must not depend on business module '" + targetModule + "'");
                    }

                    if (!sourceModule.equals(targetModule) && !"common".equals(targetModule)) {
                        if ("infrastructure".equals(targetLayer) || "domain".equals(targetLayer)) {
                            violations.add(relative + ": cross-module access to " + targetModule + "." + targetLayer
                                    + " is forbidden; communicate via " + targetModule + ".application");
                        }
                    }

                    if ("api".equals(sourceLayer) && "infrastructure".equals(targetLayer)) {
                        violations.add(relative + ": API controllers must not depend directly on infrastructure");
                    }
                }
            }
        }

        assertThat(violations)
                .as("Modular monolith boundary violations")
                .isEmpty();
    }
}

