package com.eranitor.tcc.testinfra;

import java.util.List;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/** Checks final annotation/dynamic properties immediately before bean creation. */
public final class IsolatedTestContextFactory implements ContextCustomizerFactory {
    @Override public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> attributes) {
        return new IsolationCustomizer();
    }
    private record IsolationCustomizer() implements ContextCustomizer {
        @Override public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration config) {
            context.addBeanFactoryPostProcessor(factory -> TestIsolation.verifyContext(context.getEnvironment()));
        }
    }
}
