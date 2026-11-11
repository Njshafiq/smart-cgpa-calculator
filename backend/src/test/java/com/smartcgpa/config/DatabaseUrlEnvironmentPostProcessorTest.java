package com.smartcgpa.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseUrlEnvironmentPostProcessorTest {

    @Test
    @DisplayName("Should parse standard Neon pooled connection string into datasource properties")
    void shouldParsePooledNeonUrl() {
        Map<String, Object> target = new HashMap<>();
        String raw = "postgresql://user_test:pass_secret@ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require";

        DatabaseUrlEnvironmentPostProcessor.parseAndApply(raw, "spring.datasource.", target);

        assertEquals("jdbc:postgresql://ep-restless-pond-pooler.us-east-2.aws.neon.tech/neondb?sslmode=require", target.get("spring.datasource.url"));
        assertEquals("user_test", target.get("spring.datasource.username"));
        assertEquals("pass_secret", target.get("spring.datasource.password"));
    }

    @Test
    @DisplayName("Should parse unpooled Neon connection string into Flyway properties")
    void shouldParseUnpooledNeonUrl() {
        Map<String, Object> target = new HashMap<>();
        String raw = "\"postgresql://user_test:pass_secret@ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require\"";

        DatabaseUrlEnvironmentPostProcessor.parseAndApply(raw, "spring.flyway.", target);

        assertEquals("jdbc:postgresql://ep-restless-pond.us-east-2.aws.neon.tech/neondb?sslmode=require", target.get("spring.flyway.url"));
        assertEquals("user_test", target.get("spring.flyway.user"));
        assertEquals("pass_secret", target.get("spring.flyway.password"));
    }

    @Test
    @DisplayName("Should integrate into Spring Environment when postProcessEnvironment is called")
    void shouldPostProcessEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("DATABASE_URL", "postgresql://app_user:app_pass@ep-neon-pooler.aws.neon.tech/cgpadb?sslmode=require");
        environment.setProperty("DATABASE_URL_UNPOOLED", "postgresql://app_user:app_pass@ep-neon.aws.neon.tech/cgpadb?sslmode=require");

        DatabaseUrlEnvironmentPostProcessor processor = new DatabaseUrlEnvironmentPostProcessor();
        processor.postProcessEnvironment(environment, new SpringApplication());

        assertEquals("jdbc:postgresql://ep-neon-pooler.aws.neon.tech/cgpadb?sslmode=require", environment.getProperty("spring.datasource.url"));
        assertEquals("app_user", environment.getProperty("spring.datasource.username"));
        assertEquals("app_pass", environment.getProperty("spring.datasource.password"));
        assertEquals("jdbc:postgresql://ep-neon.aws.neon.tech/cgpadb?sslmode=require", environment.getProperty("spring.flyway.url"));
        assertEquals("app_user", environment.getProperty("spring.flyway.user"));
    }
}
