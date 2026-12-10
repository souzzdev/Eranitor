package com.eranitor.tcc.testinfra;

import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Minimal Spring context: no TccApplication, JPA scan or incomplete baseline validation. */
@SpringBootTest(classes = SmokeContextPostgresIT.SmokeConfiguration.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("ciclo-integration")
class SmokeContextPostgresIT {
    private static PostgresHarness harness;
    @Autowired DataSource datasource;
    @Autowired Environment environment;

    @DynamicPropertySource static void containerProperties(DynamicPropertyRegistry registry) {
        harness = PostgresHarness.start(); // Explicit Flyway before context/beans.
        harness.runtimeProperties().forEach((key, value) -> registry.add(key, () -> value));
    }
    @AfterAll static void cleanup() { if (harness != null) harness.close(); }

    @Test void springUsesOnlyAuthorizedRuntimeConnection() throws Exception {
        try (Connection connection = datasource.getConnection(); var result = connection.createStatement().executeQuery("select current_user")) {
            assertEquals(17, connection.getMetaData().getDatabaseMajorVersion());
            assertTrue(result.next()); assertEquals("smoke_runtime", result.getString(1));
        }
        assertEquals("false", environment.getProperty("spring.flyway.enabled"));
        assertEquals("never", environment.getProperty("spring.sql.init.mode"));
        assertEquals("false", environment.getProperty("api.security.token.legacy-email.enabled"));
        assertEquals(1, harness.flyway().info().applied().length);
    }

    @Configuration(proxyBeanMethods = false)
    static class SmokeConfiguration {
        @Bean DataSource dataSource(Environment environment) {
            var dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName(environment.getRequiredProperty("spring.datasource.driver-class-name"));
            dataSource.setUrl(environment.getRequiredProperty("spring.datasource.url"));
            dataSource.setUsername(environment.getRequiredProperty("spring.datasource.username"));
            dataSource.setPassword(environment.getRequiredProperty("spring.datasource.password"));
            return dataSource;
        }
    }
}
