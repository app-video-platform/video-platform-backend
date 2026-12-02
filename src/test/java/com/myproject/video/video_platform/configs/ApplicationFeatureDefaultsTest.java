package com.myproject.video.video_platform.configs;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.FileSystemResource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApplicationFeatureDefaultsTest {
    @Test
    void normalConfigurationDisablesCommerceAndDocsAndEnablesDevelopmentRoleSwitch() throws IOException {
        var base = load("application.yml", new MutablePropertySources());
        assertEquals(Boolean.FALSE, base.getProperty("app.commerce.enabled", Boolean.class));
        assertEquals("none", base.getProperty("app.commerce.provider"));
        assertEquals(Boolean.FALSE, base.getProperty("app.commerce.fake.enabled", Boolean.class));
        assertEquals(Boolean.FALSE, base.getProperty("app.commerce.fake.auto-success", Boolean.class));
        assertEquals(Boolean.FALSE, base.getProperty("springdoc.api-docs.enabled", Boolean.class));
        assertEquals(Boolean.FALSE, base.getProperty("springdoc.swagger-ui.enabled", Boolean.class));
        assertEquals(Boolean.TRUE, base.getProperty("app.dev-role-switch.enabled", Boolean.class));
    }

    @Test
    void explicitDocsProfileEnablesDocsWithoutEnablingCommerce() throws IOException {
        var properties = new MutablePropertySources();
        load("application-docs.yml", properties);
        var docs = load("application.yml", properties);
        assertEquals(Boolean.TRUE, docs.getProperty("springdoc.api-docs.enabled", Boolean.class));
        assertEquals(Boolean.TRUE, docs.getProperty("springdoc.swagger-ui.enabled", Boolean.class));
        assertEquals(Boolean.FALSE, docs.getProperty("app.commerce.enabled", Boolean.class));
        assertEquals("none", docs.getProperty("app.commerce.provider"));
    }

    private PropertySourcesPropertyResolver load(String resource, MutablePropertySources properties) throws IOException {
        var loader = new YamlPropertySourceLoader();
        // The test resources have their own application.yml for isolated integrations.
        loader.load(resource, new FileSystemResource("src/main/resources/" + resource))
                .forEach(properties::addLast);
        return new PropertySourcesPropertyResolver(properties);
    }
}
