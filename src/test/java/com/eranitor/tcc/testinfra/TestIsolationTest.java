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
        assertIsolationRejected(() -> TestIsolation.verifyContext(env));
    }
    @Test void rejectsH2UrlInitializationCommands() {
        var env = safeEnvironment().withProperty("spring.datasource.url", "jdbc:h2:mem:test;INIT=RUNSCRIPT FROM 'https://external.invalid/a'");
        assertIsolationRejected(() -> TestIsolation.verifyContext(env));
    }
    @Test void acceptsOnlyInMemoryH2() { assertDoesNotThrow(() -> TestIsolation.verifyContext(safeEnvironment())); }
    @Test void rejectsAlternativeHikariConnectionPath() {
        var env = safeEnvironment().withProperty("spring.datasource.hikari.jdbc-url", "jdbc:postgresql://external.invalid/simulated");
        assertIsolationRejected(() -> TestIsolation.verifyContext(env));
    }
    @Test void rejectsJndi() {
        assertIsolationRejected(() -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.datasource.jndi-name", "simulated")));
    }
    @Test void rejectsExternalImport() {
        assertIsolationRejected(() -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.config.import", "optional:file:/simulated")));
    }
    @Test void rejectsDirectHibernateConnection() {
        assertIsolationRejected(() -> TestIsolation.verifyContext(safeEnvironment().withProperty("spring.jpa.properties.hibernate.connection.url", "simulated")));
    }
    @Test void rejectsEnvironmentAndJvmConnectionOverrides() {
        for (String key : java.util.List.of("SPRING_DATASOURCE_URL", "SPRING_APPLICATION_JSON", "FLYWAY_URL", "JAVA_TOOL_OPTIONS", "MAVEN_OPTS")) {
            assertIsolationRejected(() -> TestIsolation.verifyExternal(java.util.Map.of(key, "simulated"), java.util.Map.of()));
        }
        for (String key : java.util.List.of("spring.datasource.url", "spring.config.import", "spring.datasource.hikari.dataSourceClassName")) {
            assertIsolationRejected(() -> TestIsolation.verifyExternal(java.util.Map.of(), java.util.Map.of(key, "simulated")));
        }
    }
    @Test void rejectsUnauthorizedPostgresEvenOnLoopback() {
        assertIsolationRejected(() -> TestIsolation.verifyContext(safeEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/simulated")));
    }
    @Test void rejectsBeforeAnyDatasourceBeanIsCreated() {
        var connected = new java.util.concurrent.atomic.AtomicBoolean();
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.setEnvironment(safeEnvironment().withProperty("spring.datasource.jndi-name", "simulated"));
            new IsolatedTestContextFactory().createContextCustomizer(getClass(), java.util.List.of()).customizeContext(context, null);
            context.registerBean("connectionSentinel", Object.class, () -> { connected.set(true); return new Object(); });
            assertIsolationRejected(context::refresh);
            assertFalse(connected.get());
        }
    }
    @Test void rejectsImportBeforeSpringConfigDataProcessing() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setLogStartupInfo(false);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setRegisterShutdownHook(false);
        assertIsolationRejected(() -> app.run("--spring.config.import=file:/simulated-not-read.properties"));
    }
    @Test void loadsOnlyVersionedTestConfigurationWithoutOpeningDatabase() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setLogStartupInfo(false);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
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
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
            assertIsolationRejected(app::run);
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
        assertIsolationRejected(() -> TestIsolation.verifyContext(env));
    }
    @Test void directBootLaunchRejectsConnectionOverrideBeforeCreatingBeans() {
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setLogStartupInfo(false);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.setRegisterShutdownHook(false);
        assertIsolationRejected(
                () -> app.run("--spring.datasource.hikari.jdbc-url=jdbc:postgresql://external.invalid/simulated"));
    }

    @Test void rejectsIndexedImportBeforeConfigDataIsRead() {
        var env = safeEnvironment().withProperty("spring.config.import[0]", "optional:file:/simulated-not-read.properties");
        assertIsolationRejected(() -> new IsolatedTestEnvironment()
                .postProcessEnvironment(env, new org.springframework.boot.SpringApplication(EmptyConfiguration.class)));
    }

    @Test void externalImportIsRejectedBeforeLocalHttpSentinelAccess() throws Exception {
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sentinel.properties", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        server.start();
        try {
            var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
            app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
            assertIsolationRejected(() -> app.run("--spring.config.import=http://127.0.0.1:"
                    + server.getAddress().getPort() + "/sentinel.properties"));
            assertEquals(0, requests.get(), "ConfigData must not access the sentinel");
        } finally { server.stop(0); }
    }

    @Test void externalDatasourceIsRejectedBeforeObservableBeanAccess() {
        var accessed = new java.util.concurrent.atomic.AtomicInteger();
        var app = new org.springframework.boot.SpringApplication(EmptyConfiguration.class);
        app.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
        app.addInitializers(context -> ((org.springframework.context.support.GenericApplicationContext) context)
                .registerBean("dataSource", Object.class, () -> { accessed.incrementAndGet(); return new Object(); }));
        assertIsolationRejected(() -> app.run("--spring.datasource.hikari.jdbc-url=jdbc:postgresql://127.0.0.1:1/simulated"));
        assertEquals(0, accessed.get(), "No datasource bean may be created");
    }

    @Test void rejectsWildcardUnexpectedAndMixedDockerBindings() {
        for (String address : java.util.List.of("0.0.0.0", "::", "192.0.2.1", "127.0.0.2")) {
            var ports = new com.github.dockerjava.api.model.Ports();
            ports.bind(new com.github.dockerjava.api.model.ExposedPort(5432),
                    com.github.dockerjava.api.model.Ports.Binding.bindIpAndPort(address, 49152));
            assertThrows(IllegalStateException.class, () -> PostgresHarness.verifyBindings(ports, 49152));
        }
        var mixed = new com.github.dockerjava.api.model.Ports();
        mixed.bind(new com.github.dockerjava.api.model.ExposedPort(5432),
                com.github.dockerjava.api.model.Ports.Binding.bindIpAndPort("127.0.0.1", 49152));
        mixed.bind(new com.github.dockerjava.api.model.ExposedPort(5432),
                com.github.dockerjava.api.model.Ports.Binding.bindIpAndPort("0.0.0.0", 49152));
        assertThrows(IllegalStateException.class, () -> PostgresHarness.verifyBindings(mixed, 49152));
    }

    static void assertIsolationRejected(org.junit.jupiter.api.function.Executable action) {
        var error = assertThrows(RuntimeException.class, action);
        Throwable cause = error;
        while (cause != null && !(cause instanceof TestIsolation.IsolationRejectedException)) cause = cause.getCause();
        assertTrue(cause instanceof TestIsolation.IsolationRejectedException,
                "Expected explicit isolation rejection, not an unrelated startup error");
        assertEquals("TEST_ISOLATION_REJECTED", cause.getMessage());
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
