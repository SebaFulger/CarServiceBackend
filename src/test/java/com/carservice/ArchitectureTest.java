package com.carservice;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

import com.carservice.shop.Shop;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.TenantOwnedEntity;
import com.carservice.tenancy.TenantScope;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The rules of ADR 0001 and ADR 0005 that nobody would notice breaking. */
@AnalyzeClasses(packages = "com.carservice", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final Set<String> ROLES =
            Arrays.stream(Role.values()).map(Role::name).collect(Collectors.toSet());

    private static final DescribedPredicate<JavaAnnotation<?>> ROLES_ALLOWED = describe(
            "@RolesAllowed with roles that exist",
            annotation -> annotation.getRawType().isEquivalentTo(RolesAllowed.class)
                    && ROLES.containsAll(
                            Arrays.asList(annotation.as(RolesAllowed.class).value())));

    private static final DescribedPredicate<JavaAnnotation<?>> NATIVE_QUERY = describe(
            "a native @Query",
            annotation -> annotation.getRawType().isEquivalentTo(NativeQuery.class)
                    || annotation.getRawType().isEquivalentTo(Query.class)
                            && annotation.as(Query.class).nativeQuery());

    /** The other direction is an application event. */
    @ArchTest
    static final ArchRule featuresUseOnlyTheOnesBelowThem = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("auth")
            .definedBy("com.carservice.auth..")
            .layer("push")
            .definedBy("com.carservice.push..")
            .layer("document")
            .definedBy("com.carservice.document..")
            .layer("offline")
            .definedBy("com.carservice.offline..")
            .layer("erasure")
            .definedBy("com.carservice.erasure..")
            .layer("attachment")
            .definedBy("com.carservice.attachment..")
            .layer("servicerecord")
            .definedBy("com.carservice.servicerecord..")
            .layer("appointment")
            .definedBy("com.carservice.appointment..")
            .layer("maintenance")
            .definedBy("com.carservice.maintenance..")
            .layer("jobtemplate")
            .definedBy("com.carservice.jobtemplate..")
            .layer("vehicle")
            .definedBy("com.carservice.vehicle..")
            .layer("customer")
            .definedBy("com.carservice.customer..")
            .layer("user")
            .definedBy("com.carservice.user..")
            .layer("shop")
            .definedBy("com.carservice.shop..")
            .layer("mail")
            .definedBy("com.carservice.mail..")
            .layer("storage")
            .definedBy("com.carservice.storage..")
            .layer("audit")
            .definedBy("com.carservice.audit..")
            .layer("requestkey")
            .definedBy("com.carservice.requestkey..")
            .layer("tenancy")
            .definedBy("com.carservice.tenancy..")
            .layer("common")
            .definedBy("com.carservice.common..")
            .whereLayer("auth")
            .mayNotBeAccessedByAnyLayer()
            .whereLayer("push")
            .mayOnlyBeAccessedByLayers("auth")
            .whereLayer("document")
            .mayOnlyBeAccessedByLayers("auth", "push")
            .whereLayer("offline")
            .mayNotBeAccessedByAnyLayer()
            .whereLayer("erasure")
            .mayOnlyBeAccessedByLayers("auth", "push", "document")
            .whereLayer("attachment")
            .mayOnlyBeAccessedByLayers("auth", "push", "document", "offline", "erasure")
            .whereLayer("servicerecord")
            .mayOnlyBeAccessedByLayers("auth", "push", "document", "offline", "erasure", "attachment")
            .whereLayer("appointment")
            .mayOnlyBeAccessedByLayers("auth", "push", "document", "offline", "erasure", "attachment", "servicerecord")
            .whereLayer("maintenance")
            .mayOnlyBeAccessedByLayers(
                    "auth", "push", "document", "offline", "erasure", "attachment", "servicerecord", "appointment")
            .whereLayer("jobtemplate")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance")
            .whereLayer("vehicle")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate")
            .whereLayer("customer")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle")
            .whereLayer("user")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer")
            .whereLayer("shop")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user")
            .whereLayer("mail")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user",
                    "shop")
            .whereLayer("storage")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user",
                    "shop")
            .whereLayer("audit")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user",
                    "shop")
            .whereLayer("requestkey")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user",
                    "shop")
            .whereLayer("tenancy")
            .mayOnlyBeAccessedByLayers(
                    "auth",
                    "push",
                    "document",
                    "offline",
                    "erasure",
                    "attachment",
                    "servicerecord",
                    "appointment",
                    "maintenance",
                    "jobtemplate",
                    "vehicle",
                    "customer",
                    "user",
                    "shop",
                    "mail",
                    "audit",
                    "requestkey");

    /** A platform admin never sees shop data, so nothing of the platform area can even reach it (ADR 0009). */
    @ArchTest
    static final ArchRule thePlatformAreaKnowsNoFeature = noClasses()
            .that()
            .resideInAPackage("com.carservice.admin..")
            .should()
            .dependOnClassesThat(resideInAPackage("com.carservice..")
                    .and(not(resideInAnyPackage(
                            "com.carservice.admin..",
                            "com.carservice.audit..",
                            "com.carservice.tenancy..",
                            "com.carservice.common.."))));

    @ArchTest
    static final ArchRule nothingKnowsThePlatformArea = noClasses()
            .that()
            .resideOutsideOfPackage("com.carservice.admin..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("com.carservice.admin..");

    @ArchTest
    static final ArchRule controllersKnowNeitherRepositoriesNorEntities = noClasses()
            .that()
            .areAnnotatedWith(RestController.class)
            .should()
            .dependOnClassesThat()
            .areAnnotatedWith(Entity.class)
            .orShould()
            .dependOnClassesThat()
            .areAnnotatedWith(Repository.class)
            .orShould()
            .dependOnClassesThat()
            .areAssignableTo(org.springframework.data.repository.Repository.class)
            .orShould()
            .dependOnClassesThat()
            .areAssignableTo(EntityManager.class);

    @ArchTest
    static final ArchRule servicesKnowNothingOfHttp = noClasses()
            .that()
            .areAnnotatedWith(Service.class)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework.http..", "org.springframework.web..", "jakarta.servlet..");

    /** Without an annotation, any signed-in user could call the method. */
    @ArchTest
    static final ArchRule everyEndpointSaysWhoMayCallIt = methods()
            .that()
            .areMetaAnnotatedWith(RequestMapping.class)
            .and()
            .areDeclaredInClassesThat()
            .haveSimpleNameNotStartingWith("ErrorPage")
            .and()
            .areDeclaredInClassesThat()
            .resideOutsideOfPackage("com.carservice.admin..")
            .should()
            .beAnnotatedWith(ROLES_ALLOWED)
            .orShould()
            .beAnnotatedWith(PermitAll.class);

    @ArchTest
    static final ArchRule thePlatformAreaIsForPlatformAdmins = methods()
            .that()
            .areMetaAnnotatedWith(RequestMapping.class)
            .and()
            .areDeclaredInClassesThat()
            .resideInAPackage("com.carservice.admin..")
            .should()
            .beAnnotatedWith(describe(
                    "@RolesAllowed for platform admins only",
                    annotation -> annotation.getRawType().isEquivalentTo(RolesAllowed.class)
                            && List.of(annotation.as(RolesAllowed.class).value())
                                    .equals(List.of("PLATFORM_ADMIN"))))
            .orShould()
            .beAnnotatedWith(PermitAll.class);

    /** Hibernate filters by shop only what extends this class. The shop itself is loaded by the id in the session. */
    @ArchTest
    static final ArchRule entitiesBelongToAShop = classes()
            .that()
            .areAnnotatedWith(Entity.class)
            .and()
            .doNotHaveFullyQualifiedName(Shop.class.getName())
            .should()
            .beAssignableTo(TenantOwnedEntity.class);

    /**
     * Hibernate does not add the shop to native SQL. Each of these is alone with a table that belongs to no shop, but for
     * three. Erasures calls functions that name the shop in every condition. ScheduledDeletions turns the files of a
     * vehicle or a job into deletions, in one statement that names the shop. AdminShops reads a view with names of shops and
     * numbers, and writes only what locks a shop out or lets it back in: its state in shops, and the end of its sessions in
     * user_sessions, again with the shop in every condition.
     */
    @ArchTest
    static final ArchRule nativeSqlStaysWithTheTablesOutsideTheShops = noClasses()
            .that()
            .doNotHaveFullyQualifiedName("com.carservice.common.security.LoginThrottle")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.admin.AdminAccounts")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.admin.AdminShops")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.auth.Registrations")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.erasure.Erasures")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.mail.EmailQueue")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.push.PushDevices")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.storage.ScheduledDeletions")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
            .orShould()
            .callMethodWhere(describe(
                    "it creates a native query",
                    call -> call.getTarget().getName().startsWith("createNative")
                            || call.getTarget().getName().equals("createStoredProcedureQuery")));

    /** Whoever could name a key could open any file. */
    @ArchTest
    static final ArchRule onlyItsOwnPackageKnowsTheStorage = noClasses()
            .that()
            .resideOutsideOfPackage("com.carservice.storage")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("software.amazon.awssdk..");

    @ArchTest
    static final ArchRule repositoriesHaveNoNativeQueries =
            noMethods().should().beAnnotatedWith(NATIVE_QUERY).allowEmptyShould(true);

    /** Finding someone by email, and deleting ended sessions, happen before any shop is known. */
    @ArchTest
    static final ArchRule theSystemScopeStaysInTwoClasses = noClasses()
            .that()
            .doNotHaveFullyQualifiedName("com.carservice.user.Accounts")
            .and()
            .doNotHaveFullyQualifiedName("com.carservice.auth.SessionCleanup")
            .should()
            .callMethodWhere(describe(
                    "it opens the system scope",
                    call -> call.getTargetOwner().isEquivalentTo(TenantScope.class)
                            && call.getTarget().getName().equals("inSystem")));

    /** Other aggregates are named by id. Lists join what they show, so nothing loads row by row. */
    @ArchTest
    static final ArchRule entitiesHaveNoAssociations = noFields()
            .should()
            .beAnnotatedWith(ManyToOne.class)
            .orShould()
            .beAnnotatedWith(OneToMany.class)
            .orShould()
            .beAnnotatedWith(OneToOne.class)
            .orShould()
            .beAnnotatedWith(ManyToMany.class);

    /** A test could not set the time otherwise. */
    @ArchTest
    static final ArchRule theTimeComesFromTheClock = noClasses()
            .should()
            .callMethod(Instant.class, "now")
            .orShould()
            .callMethod(LocalDate.class, "now")
            .orShould()
            .callMethod(LocalDateTime.class, "now")
            .orShould()
            .callMethod(System.class, "currentTimeMillis");

    /** The compiler and the tests have springdoc and what it brings. The jar does not, so other code would fail there. */
    @ArchTest
    static final ArchRule onlyTheApiDescriptionUsesWhatTheJarLeavesOut = noClasses()
            .that()
            .resideOutsideOfPackage("com.carservice.common.openapi")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "org.springdoc..",
                    "io.swagger..",
                    "org.webjars..",
                    "com.fasterxml.jackson.[core|databind|dataformat|datatype]..");

    @ArchTest
    static final ArchRule dependenciesComeThroughTheConstructor = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
