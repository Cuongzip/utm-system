package com.utm.connectivity;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.utm.connectivity.infrastructure.config.ServiceUrlConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@DisplayName("ArchUnit DAG & Transaction Guard: connectivity")
class ConnectivityDagArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.utm.connectivity");

    @Test
    @DisplayName("Should forbid reverse HTTP clients from connectivity to flight")
    void connectivityMustNotDependOnFlightHttpClient() {
        noClasses()
                .should().haveSimpleNameContaining("FlightClient")
                .check(CLASSES);
        noMethods()
                .that().areDeclaredIn(ServiceUrlConfig.class)
                .should().haveName("getFlightUrl")
                .check(CLASSES);
    }

    @Test
    @DisplayName("Should forbid @Transactional on Kafka consumers and @Transactional self-invocation in handlers")
    void kafkaConsumersMustDelegateTransactionalWorkToSeparateHandlers() {
        noClasses()
                .that().haveSimpleNameEndingWith("Consumer")
                .should().beAnnotatedWith(Transactional.class)
                .allowEmptyShould(true)
                .check(CLASSES);
        noMethods()
                .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Consumer")
                .should().beAnnotatedWith(Transactional.class)
                .allowEmptyShould(true)
                .check(CLASSES);
        methods()
                .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Handler")
                .should(notSelfInvokeTransactionalMethods())
                .allowEmptyShould(true)
                .check(CLASSES);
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
}
