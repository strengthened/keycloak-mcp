package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** MCP_LOG_FORMAT as a system property, which the source reads before the environment variable. */
class LogFormatConfigSourceTest {

    final LogFormatConfigSource source = new LogFormatConfigSource();

    @AfterEach
    void clear() {
        System.clearProperty(LogFormatConfigSource.VARIABLE);
    }

    @ParameterizedTest
    @CsvSource({ "text,false", "json,true", "' json ',true", "'',false" })
    void mapsTheFormatToTheJsonSwitch(String format, String json) {
        System.setProperty(LogFormatConfigSource.VARIABLE, format);

        assertEquals(json, source.getValue(LogFormatConfigSource.PROPERTY));
    }

    @Test
    void unsetMeansText() {
        assumeTrue(System.getenv(LogFormatConfigSource.VARIABLE) == null, "MCP_LOG_FORMAT is set in this environment");

        assertEquals("false", source.getValue(LogFormatConfigSource.PROPERTY));
    }

    @Test
    void anyOtherFormatFailsNamingTheVariable() {
        System.setProperty(LogFormatConfigSource.VARIABLE, "yaml");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> source.getValue(LogFormatConfigSource.PROPERTY));
        assertTrue(error.getMessage().contains("MCP_LOG_FORMAT") && error.getMessage().contains("yaml"),
                error.getMessage());
    }

    @Test
    void servesOnlyItsOwnProperty() {
        assertEquals(Set.of(LogFormatConfigSource.PROPERTY), source.getPropertyNames());
        assertNull(source.getValue("quarkus.log.console.json.enabled"));
        assertEquals("LogFormatConfigSource", source.getName());
        assertEquals(200, source.getOrdinal());
    }
}
