package com.eranitor.tcc.testinfra;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmokePostgresIT {
    static PostgresHarness harness;
    @BeforeAll static void start() { harness = PostgresHarness.start(); }
    @AfterAll static void stop() { if (harness != null) harness.close(); }

    @Test void runsExplicitMigrationOnPostgresql17() throws Exception {
        try (var connection = harness.runtimeConnection(); var sql = connection.createStatement()) {
            assertEquals(17, connection.getMetaData().getDatabaseMajorVersion());
            assertEquals(7, connection.getMetaData().getDatabaseMinorVersion());
            System.out.println("PostgreSQL smoke server: " + connection.getMetaData().getDatabaseProductVersion());
            try (var result = sql.executeQuery("select current_user")) {
                assertTrue(result.next()); assertEquals("smoke_runtime", result.getString(1));
            }
        }
        assertEquals(1, harness.flyway().info().applied().length);
        harness.flyway().validate();
        assertEquals(0, harness.flyway().migrate().migrationsExecuted);
    }

    @Test void runtimeCanWriteButCannotCreateOrAlterSchema() throws Exception {
        try (var connection = harness.runtimeConnection(); var sql = connection.createStatement()) {
            sql.executeUpdate("insert into smoke.probe(id, value) values (1, 'runtime')");
            for (String ddl : java.util.List.of("create table smoke.forbidden(id integer)",
                    "alter table smoke.probe add column forbidden integer", "create table public.forbidden(id integer)")) {
                var denied = assertThrows(java.sql.SQLException.class, () -> sql.execute(ddl));
                assertEquals("42501", denied.getSQLState());
            }
            try (var absent = sql.executeQuery("select to_regclass('smoke.forbidden'), to_regclass('public.forbidden'), "
                    + "(select count(*) from information_schema.columns where table_schema='smoke' and table_name='probe' and column_name='forbidden')")) {
                assertTrue(absent.next());
                org.junit.jupiter.api.Assertions.assertNull(absent.getObject(1));
                org.junit.jupiter.api.Assertions.assertNull(absent.getObject(2));
                assertEquals(0, absent.getInt(3));
            }
            assertEquals(1, sql.executeUpdate("update smoke.probe set value='still functional' where id=1"));
            try (var allowed = sql.executeQuery("select value from smoke.probe where id=1")) {
                assertTrue(allowed.next()); assertEquals("still functional", allowed.getString(1));
            }
            assertEquals(1, sql.executeUpdate("delete from smoke.probe where id=1"));
        }
    }

    @Test void runtimeTransactionRollsBack() throws Exception {
        try (var connection = harness.runtimeConnection()) {
            connection.setAutoCommit(false);
            connection.createStatement().executeUpdate("insert into smoke.probe(id, value) values (999, 'rolled back')");
            connection.rollback();
        }
        try (var connection = harness.runtimeConnection(); var result = connection.createStatement().executeQuery("select count(*) from smoke.probe where id=999")) {
            assertTrue(result.next()); assertEquals(0, result.getInt(1));
        }
    }

    @Test void migratorIsDistinctAndNotSuperuser() throws Exception {
        try (var connection = harness.migrationConnection(); var result = connection.createStatement().executeQuery("select current_user, rolsuper, rolcreatedb, rolcreaterole from pg_roles where rolname=current_user")) {
            assertTrue(result.next()); assertEquals("smoke_migrator", result.getString(1));
            assertFalse(result.getBoolean(2)); assertFalse(result.getBoolean(3)); assertFalse(result.getBoolean(4));
        }
    }

    @Test void controlledRunnerValidatesAndMigratesIdempotently() throws Exception {
        assertEquals(0, harness.runner("validate", false));
        assertEquals(0, harness.runner("migrate", false));
        assertEquals(1, harness.flyway().info().applied().length);
    }

    @Test void controlledRunnerRejectsInheritedExternalTarget() throws Exception {
        assertNotEquals(0, harness.runner("validate", true));
    }
    @Test void cleanupAfterContainerRoleAndMigrationInitializationFailures() {
        for (var point : java.util.List.of(PostgresHarness.FailurePoint.CONTAINER_INITIALIZATION,
                PostgresHarness.FailurePoint.ROLE_INITIALIZATION, PostgresHarness.FailurePoint.MIGRATION)) {
            var captured = new java.util.concurrent.atomic.AtomicReference<PostgresHarness>();
            var failure = assertThrows(PostgresHarness.SetupFailure.class, () -> {
                try (var unexpected = PostgresHarness.start(point, captured::set)) {
                    org.junit.jupiter.api.Assertions.fail("The requested failure was not exercised");
                }
            });
            assertEquals(point, failure.stage);
            assertEquals(point, failure.observedFailure, "Unrelated setup errors must not satisfy the fixture");
            assertCleaned(captured.get());
        }
    }

    @Test void cleanupRevokesPermitAndAuthorizationAfterNormalExecution() {
        PostgresHarness completed = PostgresHarness.start();
        org.springframework.mock.env.MockEnvironment stale = new org.springframework.mock.env.MockEnvironment()
                .withProperty("spring.flyway.enabled", "false").withProperty("spring.sql.init.mode", "never");
        try (completed) {
            completed.runtimeProperties().forEach(stale::setProperty);
            TestIsolation.verifyContext(stale);
            assertTrue(java.nio.file.Files.exists(completed.authorizationFile()));
        }
        assertCleaned(completed);
        assertThrows(TestIsolation.IsolationRejectedException.class, () -> TestIsolation.verifyContext(stale));
    }

    @Test void cleanupWhenSpringContextFailsAfterHarnessStarts() {
        var listener = new org.junit.platform.launcher.listeners.SummaryGeneratingListener();
        var request = org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request()
                .selectors(org.junit.platform.engine.discovery.DiscoverySelectors.selectClass(
                        SmokeContextPostgresIT.FailingContextFixture.class)).build();
        org.junit.platform.launcher.core.LauncherFactory.create().execute(request, listener);
        var summary = listener.getSummary();
        assertEquals(1, summary.getTestsFailedCount(), "The nested fixture must fail deliberately");
        assertEquals(0, summary.getTestsSkippedCount());
        Throwable cause = summary.getFailures().getFirst().getException();
        while (cause != null && !(cause instanceof SmokeContextPostgresIT.DeliberateContextFailure)) cause = cause.getCause();
        assertTrue(cause instanceof SmokeContextPostgresIT.DeliberateContextFailure,
                "An unrelated startup error must not satisfy the failure fixture");
        assertCleaned(SmokeContextPostgresIT.completedHarness());
        var stale = new org.springframework.mock.env.MockEnvironment()
                .withProperty("spring.flyway.enabled", "false").withProperty("spring.sql.init.mode", "never");
        SmokeContextPostgresIT.lastProperties().forEach(stale::setProperty);
        assertThrows(TestIsolation.IsolationRejectedException.class, () -> TestIsolation.verifyContext(stale));
    }

    private static void assertCleaned(PostgresHarness completed) {
        assertNotEquals(null, completed.containerIdentity());
        assertThrows(com.github.dockerjava.api.exception.NotFoundException.class,
                () -> org.testcontainers.DockerClientFactory.instance().client()
                        .inspectContainerCmd(completed.containerIdentity()).exec());
        assertFalse(java.nio.file.Files.exists(completed.authorizationFile()));
        assertFalse(TestIsolation.hasPostgresPermit());
    }

}
