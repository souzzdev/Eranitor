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
    enum FailurePoint { NONE, CONTAINER_INITIALIZATION, ROLE_INITIALIZATION, MIGRATION }
    static final class SetupFailure extends IllegalStateException {
        final FailurePoint stage;
        final FailurePoint observedFailure;
        SetupFailure(FailurePoint stage, Exception cause) {
            super("Disposable PostgreSQL smoke setup failed; no fallback permitted");
            this.stage = stage;
            this.observedFailure = classify(cause);
        }
        private static FailurePoint classify(Throwable cause) {
            while (cause != null) {
                if (cause instanceof DeliberateContainerFailure) return FailurePoint.CONTAINER_INITIALIZATION;
                if (cause instanceof SQLException sql && "42710".equals(sql.getSQLState())) return FailurePoint.ROLE_INITIALIZATION;
                if (cause instanceof org.flywaydb.core.api.FlywayException
                        && cause.getMessage() != null && cause.getMessage().contains("db/absent-smoke-fixture")) {
                    return FailurePoint.MIGRATION;
                }
                cause = cause.getCause();
            }
            return FailurePoint.NONE;
        }
    }
    private static final class DeliberateContainerFailure extends IllegalStateException {}
    private final FailurePoint failurePoint;
    private String lastContainerId;
    private final String token = random();
    private final String migrationPassword = random();
    private final String runtimePassword = random();
    private final PostgreSQLContainer container = new PostgreSQLContainer(IMAGE) {
        @Override protected void waitUntilContainerStarted() {
            // JdbcDatabaseContainer's default readiness probe opens JDBC: verify identity first.
            verifyIdentity();
            if (failurePoint == FailurePoint.CONTAINER_INITIALIZATION) {
                throw new DeliberateContainerFailure();
            }
            super.waitUntilContainerStarted();
        }
    }.withDatabaseName("eranitor_smoke").withUsername("smoke_bootstrap").withPassword(random())
            .withLabel("com.eranitor.smoke", token).withReuse(false)
            .withTmpFs(Map.of("/var/lib/postgresql/data", "rw"))
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new com.github.dockerjava.api.model.PortBinding(
                            com.github.dockerjava.api.model.Ports.Binding.bindIp("127.0.0.1"),
                            new com.github.dockerjava.api.model.ExposedPort(5432))));
    private Path authorization;

    private PostgresHarness(FailurePoint failurePoint) {
        this.failurePoint = failurePoint;
        container.withStartupAttempts(1);
    }

    String containerIdentity() { return lastContainerId; }
    Path authorizationFile() { return authorization; }

    private static String random() { return UUID.randomUUID().toString().replace("-", ""); }

    static PostgresHarness start() {
        return start(FailurePoint.NONE, ignored -> {});
    }

    static PostgresHarness startPersistence() {
        return start(FailurePoint.NONE, ignored -> {}, true);
    }

    static PostgresHarness start(FailurePoint failurePoint, java.util.function.Consumer<PostgresHarness> observer) {
        return start(failurePoint, observer, false);
    }

    private static PostgresHarness start(FailurePoint failurePoint, java.util.function.Consumer<PostgresHarness> observer,
            boolean persistence) {
        var harness = new PostgresHarness(failurePoint);
        FailurePoint stage = FailurePoint.CONTAINER_INITIALIZATION;
        try {
            observer.accept(harness);
            harness.authorization = Files.createTempFile("eranitor-smoke-", ".json",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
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
            stage = FailurePoint.ROLE_INITIALIZATION;
            harness.initializeRoles();
            stage = FailurePoint.MIGRATION;
            if (failurePoint == FailurePoint.MIGRATION) {
                // Exercise a real Flyway validation failure, never an official migration.
                Flyway.configure().dataSource(harness.url(), "smoke_migrator", harness.migrationPassword)
                        .locations("classpath:db/absent-smoke-fixture").failOnMissingLocations(true).load().migrate();
            }
            if (!persistence) {
                harness.flyway().migrate();
                harness.flyway().validate();
            }
            stage = FailurePoint.NONE;
            harness.writeAuthorization();
            return harness;
        } catch (Exception ex) {
            harness.close();
            // Do not propagate JDBC/SQL configuration values in diagnostic output.
            throw new SetupFailure(stage, ex);
        }
    }

    static void verifyBindings(com.github.dockerjava.api.model.Ports ports, int expectedPort) {
        var bindings = ports == null ? null : ports.getBindings();
        var postgres = new com.github.dockerjava.api.model.ExposedPort(5432);
        var published = bindings == null ? null : bindings.get(postgres);
        if (bindings == null || bindings.size() != 1 || published == null || published.length != 1
                || !"127.0.0.1".equals(published[0].getHostIp())
                || !Integer.toString(expectedPort).equals(published[0].getHostPortSpec())) {
            throw new IllegalStateException("Unexpected disposable PostgreSQL port bindings");
        }
    }

    private void verifyIdentity() {
        lastContainerId = container.getContainerId();
        var info = container.getDockerClient().inspectContainerCmd(lastContainerId).exec();
        verifyBindings(info.getNetworkSettings().getPorts(), container.getMappedPort(5432));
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
            if (failurePoint == FailurePoint.ROLE_INITIALIZATION) {
                sql.execute("CREATE ROLE smoke_migrator"); // Deliberate duplicate role: real PostgreSQL failure.
            }
            sql.execute("CREATE ROLE smoke_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD '" + runtimePassword + "'");
            sql.execute("CREATE ROLE smoke_public NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT");
            sql.execute("CREATE SCHEMA smoke AUTHORIZATION smoke_migrator");
            sql.execute("CREATE SCHEMA ciclo_history AUTHORIZATION smoke_migrator");
            sql.execute("GRANT USAGE ON SCHEMA smoke TO smoke_runtime");
        }
    }

    Flyway flyway() {
        return Flyway.configure().dataSource(url(), "smoke_migrator", migrationPassword)
                .locations("classpath:db/smoke").schemas("smoke").defaultSchema("smoke").createSchemas(false)
                .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).load();
    }

    /** Complete chain on an empty application schema; no baseline or fixture substitution. */
    void preparePersistence() throws SQLException {
        try (var connection = migrationConnection(); var sql = connection.createStatement();
                var rows = sql.executeQuery("SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
                        + "WHERE n.nspname='smoke' AND c.relkind IN ('r','p','S')")) {
            if (!rows.next() || rows.getLong(1) != 0) throw new IllegalStateException("Persistence requires empty schema");
        }
        persistenceFlyway().migrate();
        persistenceFlyway().validate();
        grantLegacyTestAccess();
    }

    /** Synthetic runtime mapping for legacy objects, never copied to production ACLs. */
    void grantLegacyTestAccess() throws SQLException {
        try (var connection = migrationConnection(); var sql = connection.createStatement()) {
            // Synthetic legacy CRUD mapping: FOR SHARE requires UPDATE privilege on a column.
            // This is not a migration or evidence of production ACLs.
            sql.execute("GRANT UPDATE (nome,ativa,dificuldade,usuario_idusuario) ON smoke.materia TO smoke_runtime");
            sql.execute("GRANT SELECT, INSERT, DELETE ON smoke.usuario, smoke.materia, smoke.agenda, smoke.desempenho, "
                    + "smoke.tarefa, smoke.topico, smoke.tempoestudo, smoke.jwt_identidade_email TO smoke_runtime");
            sql.execute("GRANT USAGE ON SEQUENCE smoke.usuario_idusuario_seq, smoke.materia_idmateria_seq, "
                    + "smoke.agenda_idagenda_seq, smoke.desempenho_iddesempenho_seq, smoke.tarefa_idtarefa_seq, "
                    + "smoke.topico_idtopico_seq, smoke.tempoestudo_idtempoestudo_seq, smoke.jwt_identidade_email_id_seq TO smoke_runtime");
        }
    }

    /** Synthetic legacy privileges and schema selection for the full REST application only. */
    void prepareRestRuntime() throws SQLException {
        try (var connection=DriverManager.getConnection(url(),container.getUsername(),container.getPassword());var sql=connection.createStatement()) {
            sql.execute("ALTER ROLE smoke_runtime IN DATABASE eranitor_smoke SET search_path=smoke");
            sql.execute("GRANT UPDATE ON smoke.usuario TO smoke_runtime");
        }
    }

    /** Controlled ownership probe on this disposable container only; always restored by the caller. */
    void runtimeOwnsSchemaForProbe(boolean runtimeOwner) throws SQLException {
        try (var connection = DriverManager.getConnection(url(), container.getUsername(), container.getPassword());
                var sql = connection.createStatement()) {
            sql.execute("ALTER SCHEMA smoke OWNER TO " + (runtimeOwner ? "smoke_runtime" : "smoke_migrator"));
        }
    }

    Flyway persistenceFlyway() {
        return Flyway.configure().dataSource(url(), "smoke_migrator", migrationPassword)
                .locations("classpath:db/migration").schemas("smoke").defaultSchema("smoke")
                .table("flyway_schema_history_ciclo").createSchemas(false)
                .placeholders(Map.of("ciclo_schema", "smoke"))
                .initSql("SELECT set_config('eranitor.runtime_role','smoke_runtime',false), "
                        + "set_config('eranitor.public_roles','[\"smoke_public\"]',false)")
                .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).load();
    }

    /** Wrong-schema decoys for proving that explicit adoption refuses referential drift. */
    void createPublicCatalogDecoys() throws SQLException {
        try (var connection = DriverManager.getConnection(url(), container.getUsername(), container.getPassword());
                var sql = connection.createStatement()) {
            sql.execute("CREATE TABLE public.usuario (idusuario bigint PRIMARY KEY)");
            sql.execute("CREATE SEQUENCE public.usuario_idusuario_seq AS integer");
            sql.execute("GRANT REFERENCES ON public.usuario TO smoke_migrator");
            sql.execute("GRANT USAGE ON SEQUENCE public.usuario_idusuario_seq TO smoke_migrator");
        }
    }

    void restoreSyntheticBackup() throws IOException, InterruptedException {
        verifyIdentity();
        var result = container.execInContainer("sh", "-eu", "-c",
                "export PGPASSWORD=\"$POSTGRES_PASSWORD\"; "
                + "pg_dump --username \"$POSTGRES_USER\" --dbname \"$POSTGRES_DB\" --format=custom --file=/tmp/synthetic.dump; "
                + "createdb --username \"$POSTGRES_USER\" --template=template0 eranitor_restore; "
                + "pg_restore --username \"$POSTGRES_USER\" --dbname eranitor_restore --exit-on-error /tmp/synthetic.dump; "
                + "rm /tmp/synthetic.dump");
        if (result.getExitCode() != 0) throw new IllegalStateException("Synthetic container-only backup/restore failed");
    }

    Connection restoredConnection(boolean runtime) throws SQLException {
        String restoredUrl = url().replace("/eranitor_smoke", "/eranitor_restore");
        return DriverManager.getConnection(restoredUrl, runtime ? "smoke_runtime" : "smoke_migrator",
                runtime ? runtimePassword : migrationPassword);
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
        String containerId = lastContainerId != null ? lastContainerId : container.getContainerId();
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
