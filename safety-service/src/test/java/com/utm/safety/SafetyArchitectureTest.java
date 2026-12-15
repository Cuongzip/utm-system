package com.utm.safety;

import com.tngtech.archunit.base.DescribedPredicate;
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
import com.utm.contracts.client.FlightOpsClient;
import com.utm.contracts.client.RegistryClient;
import com.utm.contracts.client.TelemetryGatewayClient;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClientImpl;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.safety.emergency.infrastructure.client.AirspaceClientServiceImpl;
import com.utm.safety.emergency.infrastructure.client.DroneClientServiceImpl;
import com.utm.safety.emergency.infrastructure.client.FlightClientServiceImpl;
import com.utm.safety.emergency.infrastructure.client.HubClientServiceImpl;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientServiceImpl;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.foresight.infrastructure.client.ForesightTierHttpClient;
import com.utm.safety.foresight.infrastructure.config.ForesightServiceUrlConfig;
import com.utm.starter.security.PublicEndpoint;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.Query;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Architecture Tests: Safety Service Spring Modulith, Tier-3b DAG & Hygiene Guards")
class SafetyArchitectureTest {

    private static final int DEFAULT_MAX_LOC = 400;
    private static final int APPLICATION_MAX_LOC = 300;
    private static final Map<String, Integer> HONEST_FLOOR_LOC_ALLOWLIST = Map.of(
            "TacticalDeconflictionSolver.java", 520,
            "AStarSearchKernel.java", 480,
            "LiveSeparationEvaluator.java", 500);

    private static final Set<String> SUBMODULES = Set.of("conflict", "emergency", "alert", "foresight");
    private static final Set<String> PERSISTENCE_SUBMODULES = Set.of("conflict", "emergency", "alert");
    private static final Set<String> ALLOWED_ROLES = Set.of("admin", "atc", "hub_operator", "pilot");
    private static final Pattern ROLE_CALL_PATTERN = Pattern.compile("has(?:Any)?Role\\(([^)]+)\\)");
    private static final Pattern QUOTED_ROLE_PATTERN = Pattern.compile("['\"]([a-zA-Z0-9_-]+)['\"]");

    private static final List<Class<? extends Annotation>> MAPPING_ANNOTATIONS = List.of(
            RequestMapping.class,
            GetMapping.class,
            PostMapping.class,
            PutMapping.class,
            PatchMapping.class,
            DeleteMapping.class);

    private static final Set<String> FORBIDDEN_OUTBOUND_CLIENT_TOKENS = Set.of(
            "ConflictClient",
            "EmergencyClient",
            "AlertClient",
            "ForesightClient",
            "SimulationClient",
            "WeatherClient",
            "WeatherAisClient",
            "IntelligenceClient",
            "ExternalAisClient",
            "SafetyClient");

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importProductionClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.utm.safety");
    }

    @Test
    @DisplayName("Spring Modulith verifies exact 4 submodules (conflict, emergency, alert, foresight) with zero cycles")
    void springModulith_verifiesSubmoduleBoundariesAndZeroCycles() {
        ApplicationModules modules = ApplicationModules.of(SafetyServiceApplication.class);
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
                        "org.springframework.web.client..",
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
    @DisplayName("Strict Tier-3b DAG: zero internal HTTP among conflict/emergency/alert/foresight and outbound HTTP restricted to Tier 0/1/2")
    void tier3bDag_allowsOnlyTier012HttpClients() {
        noClasses()
                .should().dependOnClassesThat(
                        JavaClass.Predicates.resideInAPackage("com.utm.contracts.client..")
                                .and(DescribedPredicate.not(JavaClass.Predicates.belongToAnyOf(
                                        RegistryClient.class,
                                        TelemetryGatewayClient.class,
                                        FlightOpsClient.class))))
                .check(importedClasses);

        noClasses()
                .that().areNotAssignableTo(ConflictAirspaceClientImpl.class)
                .and().areNotAssignableTo(ConflictDroneCommandClientImpl.class)
                .and().areNotAssignableTo(ConflictFlightClientImpl.class)
                .and().areNotAssignableTo(ConflictTelemetryClientImpl.class)
                .and().areNotAssignableTo(AirspaceClientServiceImpl.class)
                .and().areNotAssignableTo(DroneClientServiceImpl.class)
                .and().areNotAssignableTo(FlightClientServiceImpl.class)
                .and().areNotAssignableTo(HubClientServiceImpl.class)
                .and().areNotAssignableTo(TelemetryClientServiceImpl.class)
                .and().areNotAssignableTo(ForesightTierHttpClient.class)
                .should().dependOnClassesThat().areAssignableTo(RestClient.class)
                .check(importedClasses);

        for (String forbiddenToken : FORBIDDEN_OUTBOUND_CLIENT_TOKENS) {
            noClasses()
                    .that().resideOutsideOfPackage("..api.viewmodel..")
                    .should().haveSimpleNameContaining(forbiddenToken)
                    .check(importedClasses);
        }

        noMethods()
                .that().areDeclaredInClassesThat().belongToAnyOf(
                        ConflictServiceUrlConfig.class,
                        EmergencyServiceUrlConfig.class,
                        ForesightServiceUrlConfig.class)
                .should().haveNameMatching(
                        "get(Conflict|Emergency|Alert|Foresight|Simulation|Weather|WeatherAis|Intelligence|Safety|ExternalAis|BackofficeBff)Url")
                .check(importedClasses);
    }

    @Test
    @DisplayName("Zero @Autowired field, method, constructor, or parameter injection across safety-service")
    void safetyClasses_mustNotUseAutowiredInjection() {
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
    @DisplayName("Every Spring-managed bean declares a single unambiguous constructor for Spring 7 DI")
    void springManagedBeans_mustDeclareSingleConstructor() {
        ArchCondition<JavaClass> haveSingleConstructor = new ArchCondition<>("declare a single constructor") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                boolean isSpringBean = item.isAnnotatedWith(Service.class)
                        || item.isAnnotatedWith(Component.class)
                        || item.isAnnotatedWith(Configuration.class)
                        || item.isAnnotatedWith(RestController.class);
                if (!isSpringBean || item.isInterface()) {
                    return;
                }
                int ctorCount = item.getConstructors().size();
                if (ctorCount > 1) {
                    events.add(SimpleConditionEvent.violated(item,
                            "Spring bean " + item.getFullName() + " declares " + ctorCount
                                    + " constructors; Spring 7 DI requires a single unambiguous constructor"));
                }
            }
        };

        classes().should(haveSingleConstructor).check(importedClasses);
    }

    @Test
    @DisplayName("Zero @Transactional self-invocation within the same class")
    void safetyClasses_mustNotSelfInvokeTransactionalMethods() {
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
    @DisplayName("All @RestController endpoints declare @PreAuthorize or @PublicEndpoint with strictly 4 valid roles and ZERO operator")
    void restControllerEndpoints_mustDeclarePreAuthorizeWithValidRolesOnly() {
        ArchCondition<JavaMethod> declareValidSecurityAnnotation =
                new ArchCondition<>("declare @PreAuthorize (4 roles only) or @PublicEndpoint") {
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
                            return;
                        }
                        if (method.isAnnotatedWith(PreAuthorize.class)) {
                            validateRoles(method, method.getAnnotationOfType(PreAuthorize.class).value(), events);
                        }
                        if (method.getOwner().isAnnotatedWith(PreAuthorize.class)) {
                            validateRoles(method, method.getOwner().getAnnotationOfType(PreAuthorize.class).value(), events);
                        }
                    }

                    private void validateRoles(JavaMethod method, String expression, ConditionEvents events) {
                        Matcher callMatcher = ROLE_CALL_PATTERN.matcher(expression);
                        while (callMatcher.find()) {
                            Matcher roleMatcher = QUOTED_ROLE_PATTERN.matcher(callMatcher.group(1));
                            while (roleMatcher.find()) {
                                String role = roleMatcher.group(1).toLowerCase(Locale.ROOT);
                                if (!ALLOWED_ROLES.contains(role)) {
                                    events.add(SimpleConditionEvent.violated(method,
                                            "Controller endpoint " + method.getFullName()
                                                    + " references invalid role '" + role + "' (allowed: " + ALLOWED_ROLES + ")"));
                                }
                            }
                        }
                    }
                };

        methods()
                .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .should(declareValidSecurityAnnotation)
                .check(importedClasses);
    }

    @Test
    @DisplayName("Zero cross-schema entity/repository coupling and every JPA @Entity binds explicitly to its owning schema")
    void persistenceLayer_mustIsolateSubmoduleSchemasAndBindExplicitSchemaOnEntities() {
        for (String owner : PERSISTENCE_SUBMODULES) {
            String ownerPersistence = "com.utm.safety." + owner + ".infrastructure.persistence..";
            String[] otherModules = SUBMODULES.stream()
                    .filter(other -> !other.equals(owner))
                    .map(other -> "com.utm.safety." + other + "..")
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
                        String expectedSchema = PERSISTENCE_SUBMODULES.stream()
                                .filter(mod -> pkg.startsWith("com.utm.safety." + mod + "."))
                                .findFirst()
                                .orElse("");
                        if (expectedSchema.isEmpty()) {
                            events.add(SimpleConditionEvent.violated(entityClass,
                                    "JPA entity " + entityClass.getFullName() + " must reside inside conflict, emergency, or alert"));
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

        ArchCondition<JavaMethod> qualifyNativeSqlTablesWithOwningSchema =
                new ArchCondition<>("schema-qualify native SQL table references with owning submodule schema") {
                    @Override
                    public void check(JavaMethod method, ConditionEvents events) {
                        if (!method.isAnnotatedWith(Query.class)) {
                            return;
                        }
                        Query query = method.getAnnotationOfType(Query.class);
                        if (!query.nativeQuery()) {
                            return;
                        }
                        String pkg = method.getOwner().getPackageName();
                        String expectedSchema = PERSISTENCE_SUBMODULES.stream()
                                .filter(mod -> pkg.startsWith("com.utm.safety." + mod + "."))
                                .findFirst()
                                .orElse("");
                        String sql = query.value().toLowerCase(Locale.ROOT);
                        if (expectedSchema.isEmpty() || !sql.contains(expectedSchema + ".")) {
                            events.add(SimpleConditionEvent.violated(method,
                                    "Native @Query on " + method.getFullName()
                                            + " must schema-qualify tables with '" + expectedSchema + ".'"));
                        }
                    }
                };

        methods()
                .that().areAnnotatedWith(Query.class)
                .should(qualifyNativeSqlTablesWithOwningSchema)
                .check(importedClasses);
    }

    @Test
    @DisplayName("All safety-service main Java source files satisfy strict LOC budgets with approved math/search kernel allowlist only")
    void mainJavaFiles_mustSatisfyLocLimits() throws IOException {
        Path sourceRoot = resolveMainJavaRoot();
        assertThat(Files.isDirectory(sourceRoot))
                .as("Safety-service main Java source root must exist: %s", sourceRoot)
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
                if (HONEST_FLOOR_LOC_ALLOWLIST.containsKey(fileName)) {
                    limit = HONEST_FLOOR_LOC_ALLOWLIST.get(fileName);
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
        Path direct = Path.of("src/main/java/com/utm/safety");
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("safety-service/src/main/java/com/utm/safety");
    }
}
