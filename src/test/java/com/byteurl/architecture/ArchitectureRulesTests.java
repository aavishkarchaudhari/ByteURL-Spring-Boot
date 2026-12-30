package com.byteurl.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.nio.file.Paths;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

class ArchitectureRulesTests {

    private static final String BASE_PACKAGE = "com.byteurl";

    private final JavaClasses classes =
            new ClassFileImporter().importPath(Paths.get("target/classes"));

    @Test
    void usesConstructorInjectionOnly() {
        fields().that()
                .areDeclaredInClassesThat()
                .resideInAnyPackage(BASE_PACKAGE + "..")
                .should()
                .notBeAnnotatedWith(Autowired.class)
                .andShould()
                .notBeAnnotatedWith(Value.class)
                .check(classes);
    }

    @Test
    void avoidsLegacyDateAndTimeTypes() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("java.util.Date", "java.util.Calendar", "org.joda.time..")
                .check(classes);
    }

    @Test
    void usesJakartaForLegacyJavaEePackages() {
        // javax.crypto is a JDK package; this rule targets APIs moved from Java EE to Jakarta EE.
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "javax.activation..",
                        "javax.annotation..",
                        "javax.ejb..",
                        "javax.enterprise..",
                        "javax.inject..",
                        "javax.jms..",
                        "javax.mail..",
                        "javax.persistence..",
                        "javax.resource..",
                        "javax.servlet..",
                        "javax.transaction..",
                        "javax.validation..",
                        "javax.xml.bind..",
                        "javax.xml.soap..",
                        "javax.xml.ws..")
                .check(classes);
    }

    @Test
    void doesNotDependOnLombokAtRuntime() {
        classes().should(noLombokRuntimeTypes()).check(classes);
    }

    @Test
    void avoidsDirectConsoleAndLegacyLogging() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("java.util.logging..", "java.io.PrintStream")
                .check(classes);
        classes().should(noPrintStackTraceCalls()).check(classes);
    }

    @Test
    void obtainsTimeFromInjectedClock() {
        classes().should(noDirectTimeCalls()).check(classes);
    }

    @Test
    void keepsDomainIndependentFromWeb() {
        noClasses()
                .that()
                .resideInAnyPackage("com.byteurl..domain..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("com.byteurl..web..", "org.springframework.web..")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    void keepsWebIndependentFromPersistence() {
        noClasses()
                .that()
                .resideInAnyPackage("com.byteurl..web..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("com.byteurl..persistence..")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    void notificationDoesNotDependOnIdentity() {
        noClasses()
                .that()
                .resideInAnyPackage("com.byteurl.notification..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("com.byteurl.identity..")
                .check(classes);
    }

    @Test
    void doesNotExposeJpaEntitiesThroughWeb() {
        ArchRule rule =
                classes()
                        .that()
                        .resideInAnyPackage("com.byteurl..web..")
                        .should(noJpaEntityApiTypes())
                        .allowEmptyShould(true);
        rule.check(classes);
    }

    private static ArchCondition<JavaClass> noPrintStackTraceCalls() {
        return new ArchCondition<>("not call printStackTrace") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                for (JavaMethodCall call : item.getMethodCallsFromSelf()) {
                    if (call.getName().equals("printStackTrace")) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        item, item.getName() + " calls printStackTrace"));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> noLombokRuntimeTypes() {
        return new ArchCondition<>("not depend on Lombok runtime types") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                for (Dependency dependency : item.getDirectDependenciesFromSelf()) {
                    JavaClass target = dependency.getTargetClass();
                    if (target.getName().startsWith("lombok.")
                            && !target.getName().equals("lombok.Generated")) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        item, item.getName() + " depends on " + target.getName()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> noDirectTimeCalls() {
        return new ArchCondition<>("not call direct wall-clock methods") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                for (JavaMethodCall call : item.getMethodCallsFromSelf()) {
                    if (Set.of(
                                            "java.time.Instant",
                                            "java.time.LocalDateTime",
                                            "java.time.ZonedDateTime",
                                            "java.time.OffsetDateTime")
                                    .contains(call.getTargetOwner().getName())
                            && call.getName().equals("now")) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        item,
                                        item.getName()
                                                + " calls "
                                                + call.getTargetOwner().getName()
                                                + ".now()"));
                    }
                    if (call.getTargetOwner().getName().equals("java.time.Clock")
                            && call.getName().equals("systemDefaultZone")) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        item, item.getName() + " calls Clock.systemDefaultZone()"));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> noJpaEntityApiTypes() {
        return new ArchCondition<>("not expose JPA entities") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                for (JavaMethod method : item.getMethods()) {
                    if (method.getRawReturnType().isAnnotatedWith(jakarta.persistence.Entity.class)
                            || method.getRawParameterTypes().stream()
                                    .anyMatch(
                                            type ->
                                                    type.isAnnotatedWith(
                                                            jakarta.persistence.Entity.class))) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        item,
                                        item.getName()
                                                + " exposes a JPA entity in "
                                                + method.getName()));
                    }
                }
            }
        };
    }
}
