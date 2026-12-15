package com.utm.emergency;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.utm.starter.security.PublicEndpoint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Architecture Tests: Emergency 4-Layer Boundaries & Hygiene")
class EmergencyArchitectureTest {

    private static final int DEFAULT_MAX_LOC = 400;
    private static final int APPLICATION_MAX_LOC = 300;

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.utm.emergency");

    @Test
    @DisplayName("Domain package must remain pure Java without Spring, JPA, Hibernate, RestClient, or outer layers")
    void domainMustBePureJava() {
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
                .check(CLASSES);
    }

    @Test
    @DisplayName("API layer must not depend directly on infrastructure classes")
    void apiControllersMustNotDependOnInfrastructure() {
        noClasses()
                .that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .check(CLASSES);
    }

    @Test
    @DisplayName("RestClient must be encapsulated strictly inside infrastructure package")
    void restClientMustNotLeakOutsideInfrastructure() {
        noClasses()
                .that().resideOutsideOfPackage("..infrastructure..")
                .should().dependOnClassesThat().areAssignableTo(RestClient.class)
                .check(CLASSES);
    }

    @Test
    @DisplayName("Zero @Autowired field, method, or optional constructor injection")
    void noAutowiredInjectionAllowed() {
        noFields().should().beAnnotatedWith(Autowired.class).check(CLASSES);
        noMethods().should().beAnnotatedWith(Autowired.class).check(CLASSES);
        noConstructors().should().beAnnotatedWith(Autowired.class).check(CLASSES);
    }

    @Test
    @DisplayName("No @Transactional self-invocation within the same class")
    void noTransactionalSelfInvocation() {
        methods()
                .should(notSelfInvokeTransactionalMethods())
                .check(CLASSES);
    }

    @Test
    @DisplayName("All @RestController request-mapping methods must declare @PreAuthorize or @PublicEndpoint")
    void allControllerEndpointsMustDeclareSecurityBoundary() {
        methods()
                .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .and().arePublic()
                .should(havePreAuthorizeOrPublicEndpointOnRequestMappings())
                .check(CLASSES);
    }

    @Test
    @DisplayName("All production Java files must obey strict LOC ceilings (<=400 default, <=300 application)")
    void productionJavaFilesMustObeyLocLimits() throws IOException {
        Path sourceRoot = Path.of("src/main/java");
        assertThat(sourceRoot).exists();
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(sourceRoot)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                long lineCount = Files.readAllLines(file).size();
                String normalized = file.toString().replace('\\', '/');
                int limit = normalized.contains("/application/") ? APPLICATION_MAX_LOC : DEFAULT_MAX_LOC;
                if (lineCount > limit) {
                    violations.add(normalized + " has " + lineCount + " lines (limit: " + limit + ")");
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private static ArchCondition<JavaMethod> notSelfInvokeTransactionalMethods() {
        return new ArchCondition<>("not self-invoke @Transactional methods on the same class") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                method.getMethodCallsFromSelf().forEach(call -> {
                    if (call.getTargetOwner().equals(method.getOwner())
                            && call.getTarget().resolveMember()
                                    .map(target -> target.isAnnotatedWith(Transactional.class))
                                    .orElse(false)) {
                        events.add(SimpleConditionEvent.violated(
                                method, method.getFullName() + " self-invokes @Transactional " + call.getTarget().getFullName()));
                    }
                });
            }
        };
    }

    private static ArchCondition<JavaMethod> havePreAuthorizeOrPublicEndpointOnRequestMappings() {
        return new ArchCondition<>("declare @PreAuthorize or @PublicEndpoint on every request-mapping method") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                boolean isEndpoint = method.isAnnotatedWith(GetMapping.class)
                        || method.isAnnotatedWith(PostMapping.class)
                        || method.isAnnotatedWith(PutMapping.class)
                        || method.isAnnotatedWith(DeleteMapping.class)
                        || method.isAnnotatedWith(PatchMapping.class)
                        || method.isAnnotatedWith(RequestMapping.class);
                if (!isEndpoint) {
                    return;
                }
                boolean secured = method.isAnnotatedWith(PreAuthorize.class)
                        || method.isAnnotatedWith(PublicEndpoint.class)
                        || method.getOwner().isAnnotatedWith(PreAuthorize.class)
                        || method.getOwner().isAnnotatedWith(PublicEndpoint.class);
                if (!secured) {
                    events.add(SimpleConditionEvent.violated(
                            method, method.getFullName() + " is missing @PreAuthorize or @PublicEndpoint"));
                }
            }
        };
    }
}
