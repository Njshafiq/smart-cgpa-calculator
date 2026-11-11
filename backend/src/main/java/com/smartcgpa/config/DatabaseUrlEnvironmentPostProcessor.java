package com.smartcgpa.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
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
        String databaseUrl = environment.getProperty("DATABASE_URL");
        String databaseUrlUnpooled = environment.getProperty("DATABASE_URL_UNPOOLED");

        Map<String, Object> properties = new HashMap<>();

        if (databaseUrl != null && !databaseUrl.isBlank()) {
            parseAndApply(databaseUrl, "spring.datasource.", properties);
        }

        if (databaseUrlUnpooled != null && !databaseUrlUnpooled.isBlank()) {
            parseAndApply(databaseUrlUnpooled, "spring.flyway.", properties);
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
                    int colonIdx = userInfo.indexOf(':');
                    String userKey = prefix.contains("flyway") ? prefix + "user" : prefix + "username";
                    if (colonIdx >= 0) {
                        target.put(userKey, userInfo.substring(0, colonIdx));
                        target.put(prefix + "password", userInfo.substring(colonIdx + 1));
                    } else {
                        target.put(userKey, userInfo);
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
