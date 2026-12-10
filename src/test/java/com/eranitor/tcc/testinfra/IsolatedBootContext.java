package com.eranitor.tcc.testinfra;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Protect direct SpringApplication launches, not just Spring TestContext launches. */
public final class IsolatedBootContext implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override public void initialize(ConfigurableApplicationContext context) {
        context.addBeanFactoryPostProcessor(factory -> TestIsolation.verifyContext(context.getEnvironment()));
    }
}
