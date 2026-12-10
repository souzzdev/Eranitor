package com.eranitor.tcc.testinfra;

import java.util.Map;
import java.util.Set;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;

/** Test-only fail-closed boundary. Messages deliberately exclude configuration values. */
public final class TestIsolation {
    private TestIsolation() {}

    private static final Set<String> DATABASE_KEYS = Set.of(
            "spring.datasource.url", "spring.datasource.username", "spring.datasource.password",
            "spring.datasource.driver-class-name", "spring.jpa.database-platform",
            "spring.jpa.hibernate.ddl-auto", "spring.jpa.open-in-view", "spring.jpa.show-sql",
            "spring.jpa.properties.hibernate.generate_statistics", "spring.flyway.enabled",
            "spring.sql.init.mode");
    private static final Set<String> CONFIG_LOCATIONS = Set.of(
            "classpath:/application-test.properties", "classpath:/application-ciclo-integration.properties");
    private static volatile Map<String, String> postgresPermit = Map.of();

    static void authorizePostgres(Map<String, String> properties) {
        postgresPermit = Map.copyOf(properties);
    }

    static void revokePostgres() { postgresPermit = Map.of(); }

    public static void verifyExternal(Map<String, String> environment, Map<String, String> system) {
        for (var entry : environment.entrySet()) {
            String key = entry.getKey().toUpperCase();
            if (key.startsWith("SPRING_") || key.startsWith("FLYWAY_")
                    || key.startsWith("HIBERNATE_") || key.startsWith("JAKARTA_PERSISTENCE_")
                    || Set.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "JAVA_OPTS", "MAVEN_OPTS", "MAVEN_ARGS").contains(key)) {
                if (!entry.getValue().isBlank()) throw rejection();
            }
        }
        for (var entry : system.entrySet()) {
            String key = entry.getKey();
            if (key.equals("spring.config.location") && CONFIG_LOCATIONS.contains(entry.getValue())) continue;
            String normalized = key.toLowerCase().replace("-", "").replace("_", "").replace(".", "");
            if ((normalized.startsWith("spring") && !key.startsWith("spring.test."))
                    || normalized.startsWith("flyway") || normalized.startsWith("hibernate")
                    || normalized.startsWith("jakartapersistence")) throw rejection();
        }
    }

    public static void verifyContext(ConfigurableEnvironment env) {
        for (var source : env.getPropertySources()) {
            if (!(source instanceof EnumerablePropertySource<?> enumerable)) {
                // Known framework adapters are backed by the sources checked below.
                // Unknown sources cannot be exhaustively audited for alternative connection paths.
                if (!Set.of("org.springframework.boot.context.properties.source.ConfigurationPropertySourcesPropertySource",
                        "org.springframework.boot.env.RandomValuePropertySource",
                        "org.springframework.core.env.PropertySource$StubPropertySource").contains(source.getClass().getName())) {
                    throw rejection();
                }
                continue;
            }
            for (String key : enumerable.getPropertyNames()) {
                String normalized = key.toLowerCase().replace("-", "").replace("_", "").replace(".", "");
                boolean databasePath = normalized.startsWith("springdatasource")
                        || normalized.startsWith("springjpa") || normalized.startsWith("springflyway")
                        || normalized.startsWith("springsqlinit") || normalized.startsWith("springjndi")
                        || normalized.startsWith("hibernate") || normalized.startsWith("jakartapersistence");
                if (databasePath && !DATABASE_KEYS.contains(key)) throw rejection();
                if (normalized.startsWith("springconfig") && !key.equals("spring.config.location")) throw rejection();
            }
        }
        String location = env.getProperty("spring.config.location");
        if (location != null && !CONFIG_LOCATIONS.contains(location)) throw rejection();
        if (!"false".equals(env.getProperty("spring.flyway.enabled"))
                || !"never".equals(env.getProperty("spring.sql.init.mode"))) throw rejection();
        String url = env.getProperty("spring.datasource.url", "");
        if (url.startsWith("jdbc:postgresql:")) {
            var permit = postgresPermit;
            if (permit.isEmpty() || !permit.entrySet().stream()
                    .allMatch(e -> e.getValue().equals(env.getProperty(e.getKey())))) throw rejection();
            return;
        }
        if (!url.matches("jdbc:h2:mem:[a-zA-Z0-9_]+;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
                || !"sa".equals(env.getProperty("spring.datasource.username"))
                || !"".equals(env.getProperty("spring.datasource.password"))
                || !"org.h2.Driver".equals(env.getProperty("spring.datasource.driver-class-name"))
                || !"org.hibernate.dialect.H2Dialect".equals(env.getProperty("spring.jpa.database-platform"))
                || !"create-drop".equals(env.getProperty("spring.jpa.hibernate.ddl-auto"))) throw rejection();
    }

    public static final class IsolationRejectedException extends IllegalStateException {
        private IsolationRejectedException() { super("TEST_ISOLATION_REJECTED"); }
    }

    static boolean hasPostgresPermit() { return !postgresPermit.isEmpty(); }

    static IsolationRejectedException rejection() { return new IsolationRejectedException(); }
}
