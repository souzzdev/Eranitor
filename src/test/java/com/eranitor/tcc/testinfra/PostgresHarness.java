package com.eranitor.tcc.testinfra;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Disposable synthetic schema only. Never initializes the Eranitor application. */
final class PostgresHarness implements AutoCloseable {
    static final String IMAGE = "postgres:17.7-bookworm";
    private final String token = random();
    private final String migrationPassword = random();
    private final String runtimePassword = random();
    private final PostgreSQLContainer container = new PostgreSQLContainer(IMAGE) {
        @Override protected void waitUntilContainerStarted() {
            // JdbcDatabaseContainer's default readiness probe opens JDBC: verify identity first.
            verifyIdentity();
            super.waitUntilContainerStarted();
        }
    }.withDatabaseName("eranitor_smoke").withUsername("smoke_bootstrap").withPassword(random())
            .withLabel("com.eranitor.smoke", token).withReuse(false)
            .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"));
    private Path authorization;

    private static String random() { return UUID.randomUUID().toString().replace("-", ""); }

    static PostgresHarness start() {
        var harness = new PostgresHarness();
        try {
            // Reject remote Docker selectors before Testcontainers can create anything.
            if (System.getenv("DOCKER_HOST") != null && !System.getenv("DOCKER_HOST").equals("unix:///var/run/docker.sock")
                    || System.getenv("DOCKER_CONTEXT") != null
                    || System.getenv("TESTCONTAINERS_HOST_OVERRIDE") != null) {
                throw new IllegalStateException("Only the authorized local Docker endpoint is allowed");
            }
            if (!org.testcontainers.DockerClientFactory.instance().getTransportConfig().getDockerHost()
                    .toString().equals("unix:///var/run/docker.sock")) {
                throw new IllegalStateException("Unexpected Docker transport");
            }
            harness.container.start();
            harness.verifyIdentity();
            harness.initializeRoles();
            harness.flyway().migrate();
            harness.flyway().validate();
            harness.writeAuthorization();
            return harness;
        } catch (Exception ex) {
            harness.close();
            // Do not propagate JDBC/SQL configuration values in diagnostic output.
            throw new IllegalStateException("Disposable PostgreSQL smoke setup failed; no fallback permitted");
        }
    }

    private void verifyIdentity() {
        var info = container.getDockerClient().inspectContainerCmd(container.getContainerId()).exec();
        if (!Boolean.TRUE.equals(info.getState().getRunning())
                || !IMAGE.equals(info.getConfig().getImage())
                || !token.equals(info.getConfig().getLabels().get("com.eranitor.smoke"))
                || !container.getContainerId().equals(info.getId())
                || (info.getHostConfig().getBinds() != null && info.getHostConfig().getBinds().length > 0)
                || !"localhost".equals(container.getHost()) && !"127.0.0.1".equals(container.getHost())) {
            throw new IllegalStateException("Unexpected disposable container identity");
        }
    }

    String url() {
        verifyIdentity();
        return "jdbc:postgresql://127.0.0.1:" + container.getMappedPort(5432) + "/eranitor_smoke";
    }

    private void initializeRoles() throws SQLException {
        try (var connection = DriverManager.getConnection(url(), container.getUsername(), container.getPassword());
                var sql = connection.createStatement()) {
            sql.execute("REVOKE CREATE ON SCHEMA public FROM PUBLIC");
            sql.execute("CREATE ROLE smoke_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD '" + migrationPassword + "'");
            sql.execute("CREATE ROLE smoke_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD '" + runtimePassword + "'");
            sql.execute("CREATE SCHEMA smoke AUTHORIZATION smoke_migrator");
            sql.execute("GRANT USAGE ON SCHEMA smoke TO smoke_runtime");
        }
    }

    Flyway flyway() {
        return Flyway.configure().dataSource(url(), "smoke_migrator", migrationPassword)
                .locations("classpath:db/smoke").schemas("smoke").defaultSchema("smoke").createSchemas(false)
                .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).load();
    }

    Connection runtimeConnection() throws SQLException { return DriverManager.getConnection(url(), "smoke_runtime", runtimePassword); }
    Connection migrationConnection() throws SQLException { return DriverManager.getConnection(url(), "smoke_migrator", migrationPassword); }

    Map<String, String> runtimeProperties() {
        var properties = Map.of("spring.datasource.url", url(), "spring.datasource.username", "smoke_runtime",
                "spring.datasource.password", runtimePassword, "spring.datasource.driver-class-name", "org.postgresql.Driver",
                "spring.jpa.hibernate.ddl-auto", "validate", "spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect");
        TestIsolation.authorizePostgres(properties);
        return properties;
    }

    private void writeAuthorization() throws IOException {
        authorization = Files.createTempFile("eranitor-smoke-", ".json", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(authorization, """
                {"containerId":"%s","token":"%s","port":%d,"url":"%s","user":"smoke_migrator","password":"%s","expiresAt":%d}
                """.formatted(container.getContainerId(), token, container.getMappedPort(5432), url(), migrationPassword, Instant.now().plusSeconds(600).getEpochSecond()));
    }

    int runner(String goal, boolean contaminated) throws IOException, InterruptedException {
        var process = new ProcessBuilder("python3", "scripts/safe-migrations.py", "--authorization", authorization.toString(),
                "--authorize-disposable", "--goal", goal);
        // Maven exports its own launcher variables. The authorized harness passes only
        // the minimal process environment; external callers remain fail-closed.
        process.environment().clear();
        process.environment().put("PATH", "/usr/bin:/bin");
        process.environment().put("HOME", System.getProperty("user.home"));
        if (contaminated) process.environment().put("SPRING_DATASOURCE_URL", "jdbc:postgresql://external.invalid/simulated");
        process.redirectErrorStream(true);
        var running = process.start();
        if (!running.waitFor(180, TimeUnit.SECONDS)) {
            running.destroyForcibly(); throw new IllegalStateException("Controlled runner timeout");
        }
        // Runner output is bounded and sanitized. Do not forward subprocess configuration.
        if (running.exitValue() != 0 && !contaminated) {
            // Only the controlled runner's fixed diagnostic is exposed, never Maven output.
            String output = new String(running.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (output.startsWith("Controlled ")) System.err.println(output.strip());
        }
        return running.exitValue();
    }

    @Override public void close() {
        TestIsolation.revokePostgres();
        String containerId = container.getContainerId();
        try {
            container.stop();
            if (containerId != null) {
                try {
                    container.getDockerClient().inspectContainerCmd(containerId).exec();
                    throw new IllegalStateException("Disposable container cleanup could not be confirmed");
                } catch (com.github.dockerjava.api.exception.NotFoundException removed) {
                    // Absence is the only successful cleanup outcome.
                } catch (com.github.dockerjava.api.exception.DockerException unavailable) {
                    throw new IllegalStateException("Disposable container cleanup could not be confirmed");
                }
            }
        } finally {
            if (authorization != null) {
                try { Files.deleteIfExists(authorization); }
                catch (IOException ex) { throw new IllegalStateException("Disposable authorization cleanup failed"); }
            }
        }
    }
}
