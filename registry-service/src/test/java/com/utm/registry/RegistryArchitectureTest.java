package com.utm.registry;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.utm.starter.security.PublicEndpoint;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Architecture Tests: Registry Service Spring Modulith, Tier-0 & Hygiene Guards")
class RegistryArchitectureTest {

    private static final int DEFAULT_MAX_LOC = 400;
    private static final int APPLICATION_MAX_LOC = 300;
    private static final Map<String, Integer> ALLOWLISTED_LOC_FLOORS = Map.of(
            "PolygonSpatialEngine.java", 500);

    private static final Set<String> SUBMODULES = Set.of("org", "hub", "drone", "airspace");

    private static final List<Class<? extends Annotation>> MAPPING_ANNOTATIONS = List.of(
            RequestMapping.class,
            GetMapping.class,
            PostMapping.class,
            PutMapping.class,
            PatchMapping.class,
            DeleteMapping.class);

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importProductionClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.utm.registry");
    }

    @Test
    @DisplayName("Spring Modulith verifies exact 4 submodules (org, hub, drone, airspace) with zero cycles")
    void springModulith_verifiesSubmoduleBoundariesAndZeroCycles() {
        ApplicationModules modules = ApplicationModules.of(RegistryServiceApplication.class);
        modules.verify();

        Set<String> moduleNames = modules.stream()
                .map(ApplicationModule::getIdentifier)
                .map(Object::toString)
                .collect(Collectors.toSet());
        assertThat(moduleNames).containsExactlyInAnyOrderElementsOf(SUBMODULES);
    }

    @Test
    @DisplayName("Domain layer is pure Java with zero dependencies on Spring, JPA, Hibernate, RestClient, or outer layers")
    void domainLayer_mustBePureJavaWithoutFrameworkOrOuterLayerDependencies() {
        noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "..api..",
                        "..application..",
                        "..infrastructure..")
                .check(importedClasses);
    }

    @Test
    @DisplayName("API layer must not depend directly on infrastructure layer")
    void apiLayer_mustNotDependOnInfrastructure() {
        noClasses()
                .that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .check(importedClasses);
    }

    @Test
    @DisplayName("Tier 0 invariant: registry-service has zero outbound HTTP clients (RestClient, @HttpExchange, WebClient, RestTemplate)")
    void registryService_mustHaveZeroOutboundHttpClients() {
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.web.client..",
                        "org.springframework.web.reactive.function.client..",
                        "org.springframework.web.service..",
                        "com.utm.contracts.client..")
                .check(importedClasses);
    }

    @Test
    @DisplayName("Zero @Autowired field, method, constructor, or parameter injection across registry-service")
    void registryClasses_mustNotUseAutowiredInjection() {
        ArchCondition<JavaClass> haveNoAutowiredAnywhere = new ArchCondition<>("not use @Autowired anywhere") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                item.getFields().forEach(field -> {
                    if (field.isAnnotatedWith(Autowired.class)) {
                        events.add(SimpleConditionEvent.violated(field,
                                "Field " + field.getFullName() + " uses @Autowired"));
                    }
                });
                item.getCodeUnits().forEach(unit -> {
                    if (unit.isAnnotatedWith(Autowired.class)) {
                        events.add(SimpleConditionEvent.violated(unit,
                                "Code unit " + unit.getFullName() + " uses @Autowired"));
                    }
                    for (JavaParameter parameter : unit.getParameters()) {
                        if (parameter.isAnnotatedWith(Autowired.class)) {
                            events.add(SimpleConditionEvent.violated(unit,
                                    "Parameter in " + unit.getFullName() + " uses @Autowired"));
                        }
                    }
                });
            }
        };

        classes().should(haveNoAutowiredAnywhere).check(importedClasses);
    }

    @Test
    @DisplayName("Zero @Transactional self-invocation within the same class")
    void registryClasses_mustNotSelfInvokeTransactionalMethods() {
        ArchCondition<JavaClass> haveNoTransactionalSelfInvocation =
                new ArchCondition<>("not self-invoke @Transactional methods") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        for (JavaCodeUnit unit : item.getCodeUnits()) {
                            for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
                                if (!call.getOriginOwner().equals(call.getTargetOwner())) {
                                    continue;
                                }
                                call.getTarget().resolveMember().ifPresent(targetMethod -> {
                                    if (targetMethod.isAnnotatedWith(Transactional.class)) {
                                        events.add(SimpleConditionEvent.violated(call,
                                                unit.getFullName() + " self-invokes @Transactional method "
                                                        + targetMethod.getFullName()));
                                    }
                                });
                            }
                        }
                    }
                };

        classes().should(haveNoTransactionalSelfInvocation).check(importedClasses);
    }

    @Test
    @DisplayName("Kafka consumer classes must delegate @Transactional work to separate handler beans")
    void kafkaConsumers_mustNotDeclareTransactionalDirectly() {
        noClasses()
                .that().haveSimpleNameEndingWith("Consumer")
                .should().beAnnotatedWith(Transactional.class)
                .check(importedClasses);

        methods()
                .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Consumer")
                .should().notBeAnnotatedWith(Transactional.class)
                .check(importedClasses);
    }

    @Test
    @DisplayName("All @RestController request-mapping methods declare @PreAuthorize or @PublicEndpoint")
    void restControllerEndpoints_mustDeclarePreAuthorizeOrPublicEndpoint() {
        ArchCondition<JavaMethod> declareSecurityAnnotation =
                new ArchCondition<>("declare @PreAuthorize or @PublicEndpoint") {
                    @Override
                    public void check(JavaMethod method, ConditionEvents events) {
                        boolean isRequestMapping = MAPPING_ANNOTATIONS.stream().anyMatch(method::isAnnotatedWith);
                        if (!isRequestMapping) {
                            return;
                        }
                        boolean secured = method.isAnnotatedWith(PreAuthorize.class)
                                || method.isAnnotatedWith(PublicEndpoint.class)
                                || method.getOwner().isAnnotatedWith(PreAuthorize.class);
                        if (!secured) {
                            events.add(SimpleConditionEvent.violated(method,
                                    "Controller endpoint " + method.getFullName()
                                            + " is missing @PreAuthorize or @PublicEndpoint"));
                        }
                    }
                };

        methods()
                .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .should(declareSecurityAnnotation)
                .check(importedClasses);
    }

    @Test
    @DisplayName("Zero cross-schema entity/repository coupling and every JPA @Entity binds explicitly to its owning schema")
    void persistenceLayer_mustIsolateSubmoduleSchemasAndBindExplicitSchemaOnEntities() {
        for (String owner : SUBMODULES) {
            String ownerPersistence = "com.utm.registry." + owner + ".infrastructure.persistence..";
            String[] otherModules = SUBMODULES.stream()
                    .filter(other -> !other.equals(owner))
                    .map(other -> "com.utm.registry." + other + "..")
                    .toArray(String[]::new);

            noClasses()
                    .that().resideInAnyPackage(otherModules)
                    .should().dependOnClassesThat().resideInAPackage(ownerPersistence)
                    .check(importedClasses);
        }

        ArchCondition<JavaClass> declareMatchingTableSchema =
                new ArchCondition<>("declare @Table(schema = \"<owning-module>\")") {
                    @Override
                    public void check(JavaClass entityClass, ConditionEvents events) {
                        String pkg = entityClass.getPackageName();
                        String expectedSchema = SUBMODULES.stream()
                                .filter(mod -> pkg.startsWith("com.utm.registry." + mod + "."))
                                .findFirst()
                                .orElse("");
                        if (expectedSchema.isEmpty()) {
                            events.add(SimpleConditionEvent.violated(entityClass,
                                    "JPA entity " + entityClass.getFullName() + " must reside inside a submodule"));
                            return;
                        }
                        if (!entityClass.isAnnotatedWith(Table.class)) {
                            events.add(SimpleConditionEvent.violated(entityClass,
                                    "JPA entity " + entityClass.getFullName() + " is missing @Table annotation"));
                            return;
                        }
                        Table table = entityClass.getAnnotationOfType(Table.class);
                        if (!expectedSchema.equals(table.schema())) {
                            events.add(SimpleConditionEvent.violated(entityClass,
                                    "JPA entity " + entityClass.getFullName() + " declares schema='"
                                            + table.schema() + "' but expected '" + expectedSchema + "'"));
                        }
                    }
                };

        classes()
                .that().areAnnotatedWith(Entity.class)
                .should(declareMatchingTableSchema)
                .check(importedClasses);
    }

    @Test
    @DisplayName("All registry-service main Java source files satisfy strict LOC budgets")
    void mainJavaFiles_mustSatisfyLocLimits() throws IOException {
        Path sourceRoot = resolveMainJavaRoot();
        assertThat(Files.isDirectory(sourceRoot))
                .as("Registry main Java source root must exist: %s", sourceRoot)
                .isTrue();

        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(sourceRoot)) {
            List<Path> javaFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .toList();
            assertThat(javaFiles).isNotEmpty();

            for (Path file : javaFiles) {
                long lineCount = Files.readAllLines(file).size();
                String normalized = sourceRoot.relativize(file).toString().replace('\\', '/');
                String fileName = file.getFileName().toString();
                int limit;
                if (ALLOWLISTED_LOC_FLOORS.containsKey(fileName)) {
                    limit = ALLOWLISTED_LOC_FLOORS.get(fileName);
                } else if (normalized.startsWith("application/") || normalized.contains("/application/")) {
                    limit = APPLICATION_MAX_LOC;
                } else {
                    limit = DEFAULT_MAX_LOC;
                }
                if (lineCount > limit) {
                    violations.add(String.format("%s has %d LOC (max %d)", normalized, lineCount, limit));
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private Path resolveMainJavaRoot() {
        Path direct = Path.of("src/main/java/com/utm/registry");
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("registry-service/src/main/java/com/utm/registry");
    }
}
