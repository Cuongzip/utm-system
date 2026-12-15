package com.utm.externalais;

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
import com.utm.contracts.client.SafetyClient;
import com.utm.contracts.client.TelemetryGatewayClient;
import com.utm.externalais.ai.infrastructure.client.AiAirspaceHttpClient;
import com.utm.externalais.ai.infrastructure.client.AiFlightOperationsHttpClient;
import com.utm.externalais.ai.infrastructure.client.AiSafetyReadHttpClient;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import com.utm.externalais.weather.infrastructure.client.HubClientServiceImpl;
import com.utm.externalais.weather.infrastructure.config.WeatherServiceUrlConfig;
import com.utm.starter.security.PublicEndpoint;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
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

@DisplayName("Architecture Tests: External AIS & AI Service Spring Modulith, Tier-3c DAG, 0-DB & Hygiene Guards")
class ExternalAisAiArchitectureTest {

    private static final int DEFAULT_MAX_LOC = 400;
    private static final int APPLICATION_MAX_LOC = 300;
    private static final Set<String> SUBMODULES = Set.of("weather", "ai");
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
            "SimulationClient",
            "WeatherAisClient",
            "ExternalAisClient",
            "IntelligenceClient",
            "BackofficeBffClient");

    private static JavaClasses importedClasses;

    @BeforeAll
    static void importProductionClasses() {
        importedClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.utm.externalais");
    }

    @Test
    @DisplayName("Spring Modulith verifies exact 2 submodules (weather, ai) with zero cycles")
    void springModulith_verifiesSubmoduleBoundariesAndZeroCycles() {
        ApplicationModules modules = ApplicationModules.of(ExternalAisAiServiceApplication.class);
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
    @DisplayName("Stateless 0-DB invariant: zero JPA, Hibernate, JDBC DataSource, or Liquibase dependencies in bytecode or classpath")
    void externalAisAiService_mustHaveZeroDatabaseOrJpaDependencies() {
        noClasses()
                .should().dependOnClassesThat().resideInAnyPackage(
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "org.springframework.data.jpa..",
                        "org.springframework.jdbc..",
                        "javax.sql..",
                        "liquibase..",
                        "com.zaxxer.hikari..")
                .check(importedClasses);

        assertThat(isClassPresent("javax.persistence.Entity")).isFalse();
        assertThat(isClassPresent("jakarta.persistence.Entity")).isFalse();
        assertThat(isClassPresent("com.zaxxer.hikari.HikariDataSource")).isFalse();
        assertThat(isClassPresent("liquibase.integration.spring.SpringLiquibase")).isFalse();
    }

    @Test
    @DisplayName("Strict Tier-3c DAG: outbound HTTP restricted to Tier 0/1/2/3b only with zero self-HTTP or simulation calls")
    void tier3cDag_allowsOnlyTier0123bHttpClients() {
        noClasses()
                .should().dependOnClassesThat(
                        JavaClass.Predicates.resideInAPackage("com.utm.contracts.client..")
                                .and(DescribedPredicate.not(JavaClass.Predicates.belongToAnyOf(
                                        RegistryClient.class,
                                        TelemetryGatewayClient.class,
                                        FlightOpsClient.class,
                                        SafetyClient.class))))
                .check(importedClasses);

        noClasses()
                .that().areNotAssignableTo(HubClientServiceImpl.class)
                .and().areNotAssignableTo(AiFlightOperationsHttpClient.class)
                .and().areNotAssignableTo(AiAirspaceHttpClient.class)
                .and().areNotAssignableTo(AiSafetyReadHttpClient.class)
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
                        AiServiceUrlConfig.class,
                        WeatherServiceUrlConfig.class)
                .should().haveNameMatching(
                        "get(Simulation|Weather|WeatherAis|ExternalAis|Intelligence|BackofficeBff)Url")
                .check(importedClasses);
    }

    @Test
    @DisplayName("Zero @Autowired field, method, constructor, or parameter injection across external-ais-ai-service")
    void externalAisClasses_mustNotUseAutowiredInjection() {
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
    void externalAisClasses_mustNotSelfInvokeTransactionalMethods() {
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
    @DisplayName("All external-ais-ai-service main Java source files satisfy strict LOC budgets")
    void mainJavaFiles_mustSatisfyLocLimits() throws IOException {
        Path sourceRoot = resolveMainJavaRoot();
        assertThat(Files.isDirectory(sourceRoot))
                .as("external-ais-ai-service main Java source root must exist: %s", sourceRoot)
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
                int limit = (normalized.startsWith("application/") || normalized.contains("/application/"))
                        ? APPLICATION_MAX_LOC
                        : DEFAULT_MAX_LOC;
                if (lineCount > limit) {
                    violations.add(String.format("%s has %d LOC (max %d)", normalized, lineCount, limit));
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private Path resolveMainJavaRoot() {
        Path direct = Path.of("src/main/java/com/utm/externalais");
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("external-ais-ai-service/src/main/java/com/utm/externalais");
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, ExternalAisAiArchitectureTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }
}
