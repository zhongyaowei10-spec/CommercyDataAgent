package com.commerce.dataagent.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * 将包职责和依赖方向纳入现有 Maven 测试，避免后续功能重新混入错误层级。
 */
class PackageBoundariesTest {
    private static final String ROOT = "com.commerce.dataagent.";
    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.commerce.dataagent");

    @Test
    void servicesResideInBusinessPackagesAndHaveServiceNames() {
        classes().that().resideInAPackage(ROOT + "service..")
                .and().areTopLevelClasses()
                .should().haveSimpleNameEndingWith("Service")
                .andShould().resideOutsideOfPackage(ROOT + "service")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void servicesDoNotDependOnEntryPointsOrRemoteProtocols() {
        noClasses().that().resideInAPackage(ROOT + "service..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + "controller..", ROOT + "job..", "java.net.http..",
                        "org.springframework.web.client..", "io.milvus..", "org.springframework.ai..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void servicesDelegateAuthenticationContextAccessToSecurity() {
        noClasses().that().resideInAPackage(ROOT + "service..")
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.security.core.context.SecurityContextHolder")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void integrationsDoNotDependOnBusinessServicesOrMappers() {
        noClasses().that().resideInAPackage(ROOT + "integration..")
                .should().dependOnClassesThat(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage(
                        ROOT + "controller..", ROOT + "service..", ROOT + "mapper..", ROOT + "job..")
                        .and(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages(ROOT + "mapper.query..", ROOT + "mapper.vector..", ROOT + "mapper.typehandler..")))
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void onlyReadOnlyAdapterCanAccessDedicatedQueryMappers() {
        noClasses().that().resideInAPackage(ROOT + "integration..")
                .and().doNotHaveFullyQualifiedName(ROOT + "integration.query.ReadOnlyQueryClient")
                .should().dependOnClassesThat().resideInAPackage(ROOT + "mapper.query..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void vectorPersistenceIsRestrictedToVectorAndEvaluationAdapters() {
        noClasses().that().resideInAPackage(ROOT + "integration..")
                .and().resideOutsideOfPackages(ROOT + "integration.vector..", ROOT + "integration.evaluation..")
                .should().dependOnClassesThat().resideInAnyPackage(ROOT + "mapper.vector..", ROOT + "mapper.typehandler..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void businessRulesDoNotAccessServicesOrInfrastructure() {
        noClasses().that().resideInAPackage(ROOT + "domain.rule..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + "controller..", ROOT + "service..", ROOT + "mapper..",
                        ROOT + "integration..", ROOT + "job..", ROOT + "security..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void scheduledEntriesDoNotAccessPersistenceOrIntegrations() {
        noClasses().that().resideInAPackage(ROOT + "job..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + "mapper..", ROOT + "integration..", ROOT + "domain.rule..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void controllersDoNotBypassBusinessServices() {
        noClasses().that().resideInAPackage(ROOT + "controller..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + "mapper..", ROOT + "integration..", ROOT + "domain.rule..")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void packagesAreFreeOfCycles() {
        // 协议值对象是聚合载荷，DTO/VO相互组合不形成可执行业务依赖；其I/O边界另行封闭。
        slices().matching(ROOT + "(**)").should().beFreeOfCycles()
                .ignoreDependency(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage(ROOT+"domain.dto..",ROOT+"domain.vo.."),
                        com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage(ROOT+"domain.dto..",ROOT+"domain.vo.."))
                .check(PRODUCTION_CLASSES);
    }

    @Test void protocolValuesCannotAccessBusinessOrInfrastructure() {
        noClasses().that().resideInAnyPackage(ROOT+"domain.dto..",ROOT+"domain.vo..")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT+"service..",ROOT+"mapper..",ROOT+"integration..",ROOT+"security..","java.sql..","java.net.http..")
            .check(PRODUCTION_CLASSES);
    }
    @Test void sqlGenerationHasNoExecutionOrConversationCapabilities() {
        noClasses().that().haveFullyQualifiedName(ROOT+"service.sql.SqlAgentService")
            .should().dependOnClassesThat().resideInAnyPackage(ROOT+"integration.query..",ROOT+"service.agent..")
            .check(PRODUCTION_CLASSES);
        noClasses().that().haveFullyQualifiedName(ROOT+"service.sql.SqlAgentService")
            .should().dependOnClassesThat().haveFullyQualifiedName(ROOT+"mapper.AgentConversationMapper")
            .check(PRODUCTION_CLASSES);
    }
}
