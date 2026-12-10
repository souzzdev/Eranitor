package com.eranitor.tcc.testinfra;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestIsolationTest {
    @Test void rejectsExternalDatasourceBeforeConnecting() {
        var env = safeEnvironment().withProperty("spring.datasource.url", "jdbc:postgresql://external.invalid:5432/simulated");
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(env));
    }
    @Test void rejectsH2UrlInitializationCommands() {
        var env = safeEnvironment().withProperty("spring.datasource.url", "jdbc:h2:mem:test;INIT=RUNSCRIPT FROM 'https://external.invalid/a'");
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(env));
    }
    @Test void acceptsOnlyInMemoryH2() { assertDoesNotThrow(() -> TestIsolation.verifyContext(safeEnvironment())); }
    @Test void rejectsAlternativeHikariConnectionPath() {
        var env = safeEnvironment().withProperty("spring.datasource.hikari.jdbc-url", "jdbc:postgresql://external.invalid/simulated");
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(env));
    }
    @Test void rejectsJndi() {
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.datasource.jndi-name", "simulated")));
    }
    @Test void rejectsExternalImport() {
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.config.import", "optional:file:/simulated")));
    }
    @Test void rejectsDirectHibernateConnection() {
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.jpa.properties.hibernate.connection.url", "simulated")));
    }
    @Test void rejectsEnvironmentAndJvmConnectionOverrides() {
        for (String key : java.util.List.of("SPRING_DATASOURCE_URL", "SPRING_APPLICATION_JSON", "FLYWAY_URL", "JAVA_TOOL_OPTIONS", "MAVEN_OPTS")) {
            assertThrows(IllegalStateException.class, () -> TestIsolation.verifyExternal(java.util.Map.of(key, "simulated"), java.util.Map.of()));
        }
        for (String key : java.util.List.of("spring.datasource.url", "spring.config.import", "spring.datasource.hikari.dataSourceClassName")) {
            assertThrows(IllegalStateException.class, () -> TestIsolation.verifyExternal(java.util.Map.of(), java.util.Map.of(key, "simulated")));
        }
    }
    @Test void rejectsUnauthorizedPostgresEvenOnLoopback() {
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(safeEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/simulated")));
    }
    @Test void rejectsBeforeAnyDatasourceBeanIsCreated() {
        var connected = new java.util.concurrent.atomic.AtomicBoolean();
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(safeEnvironment().withProperty("spring.datasource.jndi-name", "simulated"));
            new IsolatedTestContextFactory().createContextCustomizer(getClass(), java.util.List.of()).customizeContext(context, null);
            context.registerBean("connectionSentinel", Object.class, () -> { connected.set(true); return new Object(); });
            assertThrows(IllegalStateException.class, context::refresh);
            assertFalse(connected.get());
        }
    }
    @Test void rejectsImportBeforeSpringConfigDataProcessing() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setLogStartupInfo(false);
        app.setRegisterShutdownHook(false);
        assertThrows(IllegalStateException.class, () -> app.run("--spring.config.import=file:/simulated-not-read.properties"));
    }
    @Test void loadsOnlyVersionedTestConfigurationWithoutOpeningDatabase() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setLogStartupInfo(false);
        app.setRegisterShutdownHook(false);
        try (var context = app.run()) {
            assertEquals("classpath:/application-test.properties", context.getEnvironment().getProperty("spring.config.location"));
            assertTrue(context.getEnvironment().getRequiredProperty("spring.datasource.url").startsWith("jdbc:h2:mem:"));
            assertFalse(context.containsBean("dataSource"));
        }
    }
    @Test void processJvmOverrideFailsBeforeDatabaseBean() {
        String previous = System.getProperty("spring.datasource.url");
        try {
            System.setProperty("spring.datasource.url", "jdbc:postgresql://external.invalid/simulated");
            var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
            app.setLogStartupInfo(false);
            assertThrows(IllegalStateException.class, app::run);
        } finally {
            if (previous == null) System.clearProperty("spring.datasource.url");
            else System.setProperty("spring.datasource.url", previous);
        }
    }
    @Test void controlledRunnerNegativeTestsPass() throws Exception {
        var process = new ProcessBuilder("python3", "-B", "-m", "unittest", "discover", "-s", "scripts/tests")
                .redirectErrorStream(true).start();
        assertTrue(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), "Controlled runner negative tests failed");
    }
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    static class EmptyConfiguration {}

    @Test void rejectsNonEnumerableConnectionSource() {
        var env = safeEnvironment();
        env.getPropertySources().addFirst(new org.springframework.core.env.PropertySource<>("simulatedNonEnumerable") {
            @Override public Object getProperty(String name) {
                return name.equals("spring.datasource.hikari.jdbc-url") ? "jdbc:postgresql://external.invalid/simulated" : null;
            }
        });
        assertThrows(IllegalStateException.class, () -> TestIsolation.verifyContext(env));
    }
    @Test void directBootLaunchRejectsConnectionOverrideBeforeCreatingBeans() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setLogStartupInfo(false);
        app.setRegisterShutdownHook(false);
        assertThrows(IllegalStateException.class,
                () -> app.run("--spring.datasource.hikari.jdbc-url=jdbc:postgresql://external.invalid/simulated"));
    }

    @Test void rejectsIndexedImportBeforeConfigDataIsRead() {
        var env = safeEnvironment().withProperty("spring.config.import[0]", "optional:file:/simulated-not-read.properties");
        assertThrows(IllegalStateException.class, () -> new IsolatedTestEnvironment()
                .postProcessEnvironment(env, new org.springframework.boot.SpringApplication(EmptyConfiguration.class)));
    }

    static MockEnvironment safeEnvironment() {
        return new MockEnvironment().withProperty("spring.datasource.url", "jdbc:h2:mem:isolated;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
            .withProperty("spring.datasource.username", "sa").withProperty("spring.datasource.password", "")
            .withProperty("spring.datasource.driver-class-name", "org.h2.Driver")
            .withProperty("spring.jpa.database-platform", "org.hibernate.dialect.H2Dialect")
            .withProperty("spring.jpa.hibernate.ddl-auto", "create-drop")
            .withProperty("spring.flyway.enabled", "false").withProperty("spring.sql.init.mode", "never");
    }
}
