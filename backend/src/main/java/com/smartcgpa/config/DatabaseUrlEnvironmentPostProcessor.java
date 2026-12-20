package com.smartcgpa.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Automatically maps standard Neon DATABASE_URL and DATABASE_URL_UNPOOLED environment
 * variables into Spring Boot datasource and Flyway configuration.
 *
 * Following Neon best practices:
 * - Application traffic (HikariCP) uses pooled connection (DATABASE_URL)
 * - Schema migrations (Flyway) use direct unpooled connection (DATABASE_URL_UNPOOLED)
 *
 * <p>Startup robustness (Render free tier): a malformed DATABASE_URL used to fall
 * through silently to the localhost datasource default in application.yml, producing
 * an obscure connection-refused crash loop. It now fails fast with a message naming
 * the offending environment variable (never its value). When running on Render
 * (RENDER / RENDER_SERVICE_ID present), missing required configuration
 * (database URL, APP_JWT_SECRET, APP_AUTH_PASSWORD_RESET_HMAC_SECRET) also fails
 * fast before Flyway/Hibernate spend minutes timing out, and missing optional
 * integrations (Gemini, Google auth, SMTP, CORS origins) log a clear WARN and
 * degrade instead of killing startup.</p>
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
            parseAndApply(databaseUrl, "spring.datasource.", properties, "DATABASE_URL");
            String jdbcUrl = (String) properties.get("spring.datasource.url");
            String username = (String) properties.get("spring.datasource.username");
            String password = (String) properties.get("spring.datasource.password");
            if (jdbcUrl != null) properties.put("SPRING_DATASOURCE_URL", jdbcUrl);
            if (username != null) properties.put("SPRING_DATASOURCE_USERNAME", username);
            if (password != null) properties.put("SPRING_DATASOURCE_PASSWORD", password);
        }

        if (databaseUrlUnpooled != null && !databaseUrlUnpooled.isBlank()) {
            parseAndApply(databaseUrlUnpooled, "spring.flyway.", properties, "DATABASE_URL_UNPOOLED");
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

        if (isRenderEnvironment(environment)) {
            validateRenderConfiguration(environment, databaseUrl, databaseUrlUnpooled);
        }
    }

    private static boolean isRenderEnvironment(ConfigurableEnvironment environment) {
        String render = environment.getProperty("RENDER");
        String serviceId = environment.getProperty("RENDER_SERVICE_ID");
        return (render != null && !render.isBlank() && !"false".equalsIgnoreCase(render.trim()))
                || (serviceId != null && !serviceId.isBlank());
    }

    /**
     * Fail fast with named environment variables on Render, where a missing secret
     * otherwise surfaces only as a crash loop / hibernate-wake-error with the real
     * cause buried in deploy logs. Optional integrations only warn.
     */
    private static void validateRenderConfiguration(ConfigurableEnvironment environment,
                                                    String databaseUrl,
                                                    String databaseUrlUnpooled) {
        List<String> problems = new ArrayList<>();

        boolean hasDatabase = isPresent(databaseUrl)
                || isPresent(environment.getProperty("SPRING_DATASOURCE_URL"));
        if (!hasDatabase) {
            problems.add("DATABASE_URL (or SPRING_DATASOURCE_URL) is not set; "
                    + "the app would fall back to a localhost database that does not exist on Render");
        }

        String jwtSecret = environment.getProperty("APP_JWT_SECRET");
        if (!isPresent(jwtSecret) || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            problems.add("APP_JWT_SECRET is missing or shorter than 32 bytes (256 bits)");
        }

        String hmacSecret = environment.getProperty("APP_AUTH_PASSWORD_RESET_HMAC_SECRET");
        if (!isPresent(hmacSecret) || hmacSecret.trim().length() < 32) {
            problems.add("APP_AUTH_PASSWORD_RESET_HMAC_SECRET is missing or shorter than 32 characters");
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "Smart CGPA backend cannot start on Render - required environment variable(s) "
                            + "missing/invalid: " + String.join("; ", problems)
                            + ". Set them in Render dashboard -> service -> Environment, then redeploy. "
                            + "(Values are intentionally not printed.)");
        }

        // Optional integrations: degrade with a WARN, never block startup.
        if (!isPresent(databaseUrlUnpooled)) {
            warn("DATABASE_URL_UNPOOLED is not set; Flyway migrations will run through the pooled "
                    + "DATABASE_URL connection. Neon recommends the direct (unpooled) connection for migrations.");
        }
        if (!isPresent(environment.getProperty("GEMINI_API_KEY"))) {
            warn("GEMINI_API_KEY is not set; Gemini Vision extraction is disabled and OCR/manual review will be used.");
        }
        if (!isPresent(environment.getProperty("GOOGLE_CLIENT_ID"))) {
            warn("GOOGLE_CLIENT_ID is not set; Google sign-in is disabled (email/password login still works).");
        }
        if (!isPresent(environment.getProperty("SPRING_MAIL_HOST"))) {
            warn("SPRING_MAIL_HOST is not set; password-reset emails cannot be delivered.");
        }
        if (!isPresent(environment.getProperty("APP_CORS_ALLOWED_ORIGINS"))) {
            warn("APP_CORS_ALLOWED_ORIGINS is not set; CORS defaults to localhost origins only, "
                    + "so the deployed frontend will be blocked by the browser.");
        }
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static void warn(String message) {
        // Logging is not initialized yet at EnvironmentPostProcessor stage;
        // stderr is captured in Render deploy/runtime logs.
        System.err.println("[WARN] Smart CGPA startup config: " + message);
    }

    static void parseAndApply(String rawUrl, String prefix, Map<String, Object> target) {
        parseAndApply(rawUrl, prefix, target, "DATABASE_URL");
    }

    static void parseAndApply(String rawUrl, String prefix, Map<String, Object> target, String envVarName) {
        if (rawUrl == null) {
            return;
        }
        String cleanUrl = rawUrl.trim();
        // Tolerate values pasted with surrounding quotes, e.g. from a .env file.
        if (cleanUrl.length() >= 2
                && ((cleanUrl.startsWith("\"") && cleanUrl.endsWith("\""))
                || (cleanUrl.startsWith("'") && cleanUrl.endsWith("'")))) {
            cleanUrl = cleanUrl.substring(1, cleanUrl.length() - 1).trim();
        }
        if (cleanUrl.isEmpty()) {
            return;
        }

        String lower = cleanUrl.toLowerCase(Locale.ROOT);
        if (lower.startsWith("jdbc:postgresql://") || lower.startsWith("jdbc:postgres://")) {
            // Already a JDBC URL; normalize the scheme and libpq-style parameter name.
            String jdbcUrl = "jdbc:postgresql://" + cleanUrl.substring(cleanUrl.indexOf("://") + 3);
            target.put(prefix + "url", renameChannelBinding(jdbcUrl));
            return;
        }
        if (!lower.startsWith("postgres://") && !lower.startsWith("postgresql://")) {
            throw new IllegalStateException(envVarName + " has an unsupported format: expected it to start with "
                    + "postgresql://, postgres:// or jdbc:postgresql://. Fix " + envVarName
                    + " in the deployment environment (value not printed).");
        }

        URI uri;
        try {
            uri = URI.create(cleanUrl.replaceFirst("(?i)^(postgres|postgresql)://", "http://"));
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(envVarName + " is not a parseable connection URL. "
                    + "Re-copy it from the database provider (value not printed).", ex);
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalStateException(envVarName + " does not contain a valid database host. "
                    + "Re-copy it from the database provider (value not printed).");
        }
        String path = uri.getRawPath();
        if (path == null || path.length() <= 1) {
            throw new IllegalStateException(envVarName + " does not contain a database name "
                    + "(expected postgresql://user:password@host/<database>). Fix " + envVarName
                    + " in the deployment environment (value not printed).");
        }

        StringBuilder jdbcUrl = new StringBuilder("jdbc:postgresql://");
        if (host.contains(":")) {
            jdbcUrl.append('[').append(host).append(']'); // IPv6 literal
        } else {
            jdbcUrl.append(host);
        }
        if (uri.getPort() > 0) {
            jdbcUrl.append(':').append(uri.getPort());
        }
        jdbcUrl.append(path);

        List<String> queryParams = new ArrayList<>();
        boolean hasSslMode = false;
        String rawQuery = uri.getRawQuery();
        if (rawQuery != null && !rawQuery.isBlank()) {
            for (String pair : rawQuery.split("&")) {
                if (pair.isBlank()) {
                    continue;
                }
                String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
                if ("channel_binding".equalsIgnoreCase(key)) {
                    // pgJDBC's property is channelBinding; the libpq spelling is silently ignored.
                    pair = "channelBinding" + pair.substring(key.length());
                } else if ("sslmode".equalsIgnoreCase(key)) {
                    hasSslMode = true;
                }
                queryParams.add(pair);
            }
        }
        boolean localHost = host.equalsIgnoreCase("localhost")
                || host.equals("127.0.0.1") || host.equals("::1");
        if (!hasSslMode && !localHost) {
            queryParams.add("sslmode=require");
        }
        if (!queryParams.isEmpty()) {
            jdbcUrl.append('?').append(String.join("&", queryParams));
        }
        target.put(prefix + "url", jdbcUrl.toString());

        String rawUserInfo = uri.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isBlank()) {
            // Split on the first raw ':' BEFORE decoding, so an encoded ':' (%3A)
            // inside the password is not mistaken for the user/password separator,
            // and decode percent-escapes without turning a literal '+' into a space
            // (URLDecoder would, corrupting passwords containing '+').
            int colonIdx = rawUserInfo.indexOf(':');
            String userKey = prefix.contains("flyway") ? prefix + "user" : prefix + "username";
            if (colonIdx >= 0) {
                target.put(userKey, percentDecode(rawUserInfo.substring(0, colonIdx)));
                target.put(prefix + "password", percentDecode(rawUserInfo.substring(colonIdx + 1)));
            } else {
                target.put(userKey, percentDecode(rawUserInfo));
            }
        }
    }

    private static String renameChannelBinding(String jdbcUrl) {
        return jdbcUrl.replaceAll("(?i)([?&])channel_binding=", "$1channelBinding=");
    }

    private static String percentDecode(String value) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' && i + 2 < value.length()) {
                int hi = Character.digit(value.charAt(i + 1), 16);
                int lo = Character.digit(value.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    bytes.write((hi << 4) + lo);
                    i += 2;
                    continue;
                }
            }
            byte[] encoded = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
            bytes.write(encoded, 0, encoded.length);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
