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
            assertThrows(java.sql.SQLException.class, () -> sql.execute("create table smoke.forbidden(id integer)"));
            assertThrows(java.sql.SQLException.class, () -> sql.execute("alter table smoke.probe add column forbidden integer"));
            assertThrows(java.sql.SQLException.class, () -> sql.execute("create table public.forbidden(id integer)"));
            sql.executeUpdate("delete from smoke.probe where id=1");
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
}
