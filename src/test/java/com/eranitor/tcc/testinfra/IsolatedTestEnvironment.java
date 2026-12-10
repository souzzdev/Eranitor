package com.eranitor.tcc.testinfra;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/** Runs before ConfigData imports, including when launched from an IDE. */
public final class IsolatedTestEnvironment implements EnvironmentPostProcessor, Ordered {
    @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 9; }

    @Override public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        Map<String, String> system = new HashMap<>();
        System.getProperties().forEach((k, v) -> system.put(k.toString(), v.toString()));
        TestIsolation.verifyExternal(System.getenv(), system);
        // Check indexed/relaxed keys too: ConfigData binds import[0] as an import.
        // This must happen before ConfigData can read a file or remote location.
        for (var source : env.getPropertySources()) {
            if (source instanceof org.springframework.core.env.EnumerablePropertySource<?> enumerable) {
                for (String key : enumerable.getPropertyNames()) {
                    String normalized = key.toLowerCase(java.util.Locale.ROOT)
                            .replace("-", "").replace("_", "").replace(".", "");
                    if (normalized.startsWith("springconfig") && !key.equals("spring.config.location")) {
                        throw new IllegalStateException("External test configuration rejected");
                    }
                }
            }
        }
        String location = env.getProperty("spring.config.location", "classpath:/application-test.properties");
        if (!location.equals("classpath:/application-test.properties")
                && !location.equals("classpath:/application-ciclo-integration.properties")) {
            throw new IllegalStateException("External test config location rejected");
        }
        env.getPropertySources().addFirst(new MapPropertySource("isolatedTestConfig", Map.of("spring.config.location", location)));
    }
}
