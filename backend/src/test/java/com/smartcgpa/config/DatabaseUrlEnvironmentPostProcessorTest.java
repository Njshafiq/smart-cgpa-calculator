package com.smartcgpa.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessorsFactory;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseUrlEnvironmentPostProcessorTest {

    @Configuration
    @EnableConfigurationProperties
    static class TestMinimalConfig {
    }

    @Test
    @DisplayName("Should check whether EnvironmentPostProcessor is registered and discovered by Spring Boot")
    void shouldCheckDiscovery() {
        EnvironmentPostProcessorsFactory factory = EnvironmentPostProcessorsFactory.fromSpringFactories(getClass().getClassLoader());
        List<EnvironmentPostProcessor> processors = factory.getEnvironmentPostProcessors(new DeferredLogs(), null);
        boolean found = processors.stream().anyMatch(p -> p instanceof DatabaseUrlEnvironmentPostProcessor);
        assertTrue(found, "DatabaseUrlEnvironmentPostProcessor MUST be discovered by Spring Boot EnvironmentPostProcessorsFactory");
    }

    @Test
    @DisplayName("Should reproduce production configuration with prod profile and Neon DATABASE_URL")
    void shouldReproduceProductionConfiguration() {
        System.setProperty("DATABASE_URL", "postgresql://neon_user:neon_pass@ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require");
        System.setProperty("DATABASE_URL_UNPOOLED", "postgresql://neon_user:neon_pass@ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require");
        try {
            SpringApplication app = new SpringApplication(TestMinimalConfig.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setAdditionalProfiles("prod");

            ConfigurableApplicationContext context = app.run();
            try {
                Environment env = context.getEnvironment();

                // 1. Verify pooled datasource mapping
                assertEquals("jdbc:postgresql://ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require",
                        env.getProperty("spring.datasource.url"));
                assertEquals("neon_user", env.getProperty("spring.datasource.username"));
                assertEquals("neon_pass", env.getProperty("spring.datasource.password"));

                // 2. Verify uppercase environment variable mappings
                assertEquals("jdbc:postgresql://ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require",
                        env.getProperty("SPRING_DATASOURCE_URL"));
                assertEquals("neon_user", env.getProperty("SPRING_DATASOURCE_USERNAME"));
                assertEquals("neon_pass", env.getProperty("SPRING_DATASOURCE_PASSWORD"));

                // 3. Verify unpooled Flyway migration mapping
                assertEquals("jdbc:postgresql://ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require",
                        env.getProperty("spring.flyway.url"));
                assertEquals("neon_user", env.getProperty("spring.flyway.user"));
                assertEquals("neon_user", env.getProperty("spring.flyway.username"));
                assertEquals("neon_pass", env.getProperty("spring.flyway.password"));
                assertEquals("jdbc:postgresql://ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require",
                        env.getProperty("SPRING_FLYWAY_URL"));

                // 4. Verify no fallback to localhost
                assertFalse(env.getProperty("spring.datasource.url").contains("localhost:5432"),
                        "Datasource URL must not contain localhost:5432");
            } finally {
                context.close();
            }
        } finally {
            System.clearProperty("DATABASE_URL");
            System.clearProperty("DATABASE_URL_UNPOOLED");
        }
    }

    @Test
    @DisplayName("Should preserve H2 in-memory test isolation when active profile is test")
    void shouldPreserveH2WhenTestProfileIsActive() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");
        environment.setProperty("DATABASE_URL", "postgresql://app_user:app_pass@ep-neon-pooler.aws.neon.tech/cgpadb?sslmode=require");
        environment.setProperty("spring.datasource.url", "jdbc:h2:mem:testdb");

        DatabaseUrlEnvironmentPostProcessor processor = new DatabaseUrlEnvironmentPostProcessor();
        processor.postProcessEnvironment(environment, new SpringApplication());

        assertEquals("jdbc:h2:mem:testdb", environment.getProperty("spring.datasource.url"));
        assertNull(environment.getProperty("spring.datasource.username"));
    }

    @Test
    @DisplayName("Should parse standard Neon pooled connection string with encoded credentials and sslmode")
    void shouldParsePooledNeonUrl() {
        Map<String, Object> target = new HashMap<>();
        String raw = "postgresql://user_test%40org:p%40ss_secret@ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require";

        DatabaseUrlEnvironmentPostProcessor.parseAndApply(raw, "spring.datasource.", target);

        assertEquals("jdbc:postgresql://ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require", target.get("spring.datasource.url"));
        assertEquals("user_test@org", target.get("spring.datasource.username"));
        assertEquals("p@ss_secret", target.get("spring.datasource.password"));
    }

    @Test
    @DisplayName("Should parse unpooled Neon connection string into Flyway properties with quotes stripped")
    void shouldParseUnpooledNeonUrl() {
        Map<String, Object> target = new HashMap<>();
        String raw = "\"postgresql://user_test:pass_secret@ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require\"";

        DatabaseUrlEnvironmentPostProcessor.parseAndApply(raw, "spring.flyway.", target);

        assertEquals("jdbc:postgresql://ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require", target.get("spring.flyway.url"));
        assertEquals("user_test", target.get("spring.flyway.user"));
        assertEquals("pass_secret", target.get("spring.flyway.password"));
    }
}
