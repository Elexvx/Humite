package com.elexvx.humite;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RestController;

/**
 * Automated Clean Architecture & Acyclic Dependencies Principle (ADP / SDP) Fitness Functions
 * guarding all 15 top-level bounded contexts of Humite against dependency cycles and layer inversions.
 */
@AnalyzeClasses(packages = "com.elexvx.humite", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureFitnessTest {

    @ArchTest
    static final ArchRule topLevelPackagesMustBeCompletelyFreeOfCycles =
            slices().matching("com.elexvx.humite.(*)..")
                    .should().beFreeOfCycles()
                    .because("Clean Architecture ADP forbids cycles across top-level business modules");

    @ArchTest
    static final ArchRule commonKernelMustHaveZeroOutgoingBusinessDependencies =
            noClasses().that().resideInAPackage("com.elexvx.humite.common..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.elexvx.humite.audit..",
                            "com.elexvx.humite.config..",
                            "com.elexvx.humite.users..",
                            "com.elexvx.humite.auth..",
                            "com.elexvx.humite.catalog..",
                            "com.elexvx.humite.filemanagement..",
                            "com.elexvx.humite.articles..",
                            "com.elexvx.humite.ingestion..",
                            "com.elexvx.humite.annotations..",
                            "com.elexvx.humite.ai..",
                            "com.elexvx.humite.reading..",
                            "com.elexvx.humite.vault..",
                            "com.elexvx.humite.updates..",
                            "com.elexvx.humite.web..")
                    .because("common is the stable shared kernel (I = 0) and must never depend on upper business packages");

    @ArchTest
    static final ArchRule usersDomainMustNotDependOnAuthOrFileManagement =
            noClasses().that().resideInAPackage("com.elexvx.humite.users..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.elexvx.humite.auth..",
                            "com.elexvx.humite.filemanagement..",
                            "com.elexvx.humite.ai..",
                            "com.elexvx.humite.catalog..",
                            "com.elexvx.humite.ingestion..")
                    .because("users is a core identity domain beneath auth and storage adapters");

    @ArchTest
    static final ArchRule catalogDomainMustNotDependOnAdaptersOrAi =
            noClasses().that().resideInAPackage("com.elexvx.humite.catalog..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.elexvx.humite.filemanagement..",
                            "com.elexvx.humite.ingestion..",
                            "com.elexvx.humite.ai..",
                            "com.elexvx.humite.articles..",
                            "com.elexvx.humite.annotations..",
                            "com.elexvx.humite.reading..")
                    .because("catalog owns domain ports and must remain independent of storage, ingestion, and AI adapters");

    @ArchTest
    static final ArchRule repositoriesMustNeverDependOnRestControllers =
            noClasses().that().areAnnotatedWith(Repository.class)
                    .should().dependOnClassesThat().areAnnotatedWith(RestController.class)
                    .because("persistence gateways must never depend on HTTP transport controllers");
}
