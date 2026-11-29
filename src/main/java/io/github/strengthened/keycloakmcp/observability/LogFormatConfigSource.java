package io.github.strengthened.keycloakmcp.observability;

import java.util.Set;

import org.eclipse.microprofile.config.spi.ConfigSource;

/**
 * Serves {@value #PROPERTY} from {@code MCP_LOG_FORMAT} ({@code text}, the default, or {@code json}), so
 * {@code quarkus.log.console.json.enabled} can take a boolean from a word. Any other value stops startup with an error
 * naming the variable. The variable is read on every lookup, never cached, because a native image runs this class'
 * static initialization at build time.
 */
public class LogFormatConfigSource implements ConfigSource {

    static final String PROPERTY = "keycloak-mcp.log.json";
    static final String VARIABLE = "MCP_LOG_FORMAT";

    @Override
    public Set<String> getPropertyNames() {
        return Set.of(PROPERTY);
    }

    @Override
    public String getValue(String propertyName) {
        if (!PROPERTY.equals(propertyName)) {
            return null;
        }
        String format = System.getProperty(VARIABLE, System.getenv(VARIABLE));
        return switch (format == null ? "text" : format.trim()) {
            case "", "text" -> "false";
            case "json" -> "true";
            default -> throw new IllegalArgumentException(
                    VARIABLE + " must be text or json, not '" + format + "'");
        };
    }

    @Override
    public String getName() {
        return LogFormatConfigSource.class.getSimpleName();
    }

    @Override
    public int getOrdinal() {
        // Below application.properties (250), which only refers to the property
        return 200;
    }
}
