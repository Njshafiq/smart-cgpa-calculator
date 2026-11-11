package com.smartcgpa.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Automatically maps standard Neon DATABASE_URL and DATABASE_URL_UNPOOLED environment
 * variables into Spring Boot datasource and Flyway configuration.
 *
 * Following Neon best practices:
 * - Application traffic (HikariCP) uses pooled connection (DATABASE_URL)
 * - Schema migrations (Flyway) use direct unpooled connection (DATABASE_URL_UNPOOLED)
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        // Preserve in-memory H2 test isolation when test profile is active
        if (Arrays.asList(environment.getActiveProfiles()).contains("test")) {
            return;
        }

        String databaseUrl = environment.getProperty("DATABASE_URL");
        String databaseUrlUnpooled = environment.getProperty("DATABASE_URL_UNPOOLED");

        Map<String, Object> properties = new HashMap<>();

        if (databaseUrl != null && !databaseUrl.isBlank()) {
            parseAndApply(databaseUrl, "spring.datasource.", properties);
            String jdbcUrl = (String) properties.get("spring.datasource.url");
            String username = (String) properties.get("spring.datasource.username");
            String password = (String) properties.get("spring.datasource.password");
            if (jdbcUrl != null) properties.put("SPRING_DATASOURCE_URL", jdbcUrl);
            if (username != null) properties.put("SPRING_DATASOURCE_USERNAME", username);
            if (password != null) properties.put("SPRING_DATASOURCE_PASSWORD", password);
        }

        if (databaseUrlUnpooled != null && !databaseUrlUnpooled.isBlank()) {
            parseAndApply(databaseUrlUnpooled, "spring.flyway.", properties);
            String flywayUrl = (String) properties.get("spring.flyway.url");
            String flywayUser = (String) properties.get("spring.flyway.user");
            String flywayPassword = (String) properties.get("spring.flyway.password");
            if (flywayUrl != null) {
                properties.put("SPRING_FLYWAY_URL", flywayUrl);
            }
            if (flywayUser != null) {
                properties.put("spring.flyway.username", flywayUser);
                properties.put("SPRING_FLYWAY_USER", flywayUser);
                properties.put("SPRING_FLYWAY_USERNAME", flywayUser);
            }
            if (flywayPassword != null) {
                properties.put("SPRING_FLYWAY_PASSWORD", flywayPassword);
            }
        }

        if (!properties.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource("neonDatabaseProperties", properties));
        }
    }

    static void parseAndApply(String rawUrl, String prefix, Map<String, Object> target) {
        if (rawUrl == null) {
            return;
        }
        String cleanUrl = rawUrl.trim();
        if (cleanUrl.startsWith("\"") && cleanUrl.endsWith("\"") && cleanUrl.length() >= 2) {
            cleanUrl = cleanUrl.substring(1, cleanUrl.length() - 1).trim();
        }

        if (cleanUrl.startsWith("postgres://") || cleanUrl.startsWith("postgresql://")) {
            try {
                String parseable = cleanUrl.replaceFirst("^(postgres|postgresql)://", "http://");
                URI uri = URI.create(parseable);
                String userInfo = uri.getUserInfo();
                String host = uri.getHost();
                int port = uri.getPort();
                String path = uri.getPath();
                String query = uri.getQuery();

                StringBuilder jdbcUrl = new StringBuilder("jdbc:postgresql://")
                        .append(host);
                if (port > 0) {
                    jdbcUrl.append(":").append(port);
                }
                if (path != null && !path.isBlank()) {
                    jdbcUrl.append(path);
                }
                if (query != null && !query.isBlank()) {
                    jdbcUrl.append("?").append(query);
                    if (!query.contains("sslmode=")) {
                        jdbcUrl.append("&sslmode=require");
                    }
                } else {
                    jdbcUrl.append("?sslmode=require");
                }

                target.put(prefix + "url", jdbcUrl.toString());

                if (userInfo != null && !userInfo.isBlank()) {
                    String decodedUserInfo = URLDecoder.decode(userInfo, StandardCharsets.UTF_8);
                    int colonIdx = decodedUserInfo.indexOf(':');
                    String userKey = prefix.contains("flyway") ? prefix + "user" : prefix + "username";
                    if (colonIdx >= 0) {
                        target.put(userKey, decodedUserInfo.substring(0, colonIdx));
                        target.put(prefix + "password", decodedUserInfo.substring(colonIdx + 1));
                    } else {
                        target.put(userKey, decodedUserInfo);
                    }
                }
            } catch (Exception ex) {
                if (cleanUrl.startsWith("postgresql://")) {
                    target.put(prefix + "url", "jdbc:" + cleanUrl);
                } else if (cleanUrl.startsWith("postgres://")) {
                    target.put(prefix + "url", "jdbc:postgresql://" + cleanUrl.substring("postgres://".length()));
                }
            }
        } else if (cleanUrl.startsWith("jdbc:postgresql:")) {
            target.put(prefix + "url", cleanUrl);
        }
    }
}
