package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.tools.ToolAudit.Entry;
import io.github.strengthened.keycloakmcp.tools.ToolAudit.Line;
import io.github.strengthened.keycloakmcp.tools.ToolAudit.Outcome;

class ToolAuditLineTest {

    @Test
    void lineHoldsEveryFieldQuoted() {
        Line line = new Line("getUser", "acme", "154ea35c", null, Outcome.OK, 12, "0123456789abcdef");

        assertEquals("tool=\"getUser\" realm=\"acme\" caller=\"154ea35c\" outcome=\"ok\" durationMs=12"
                + " session=\"0123456789abcdef\"", line.text());
    }

    @Test
    void absentRealmAndCallerNameAreLeftOut() {
        Line line = new Line("listRealms", null, "154ea35c", null, Outcome.TOOL_ERROR, 3, "0123456789abcdef");

        assertFalse(line.text().contains("realm="), line.text());
        assertFalse(line.text().contains("callerName="), line.text());
        assertFalse(line.mdc().containsKey("realm"), line.mdc().toString());
    }

    @Test
    void callerNameFollowsTheCaller() {
        Line line = new Line("getRealm", "acme", "154ea35c", "jdoe", Outcome.DECLINED, 3, "0123456789abcdef");

        assertTrue(line.text().contains("caller=\"154ea35c\" callerName=\"jdoe\" outcome=\"declined\""),
                line.text());
        assertEquals("jdoe", line.mdc().get("callerName"));
    }

    @Test
    void clientValuesCannotBreakTheLine() {
        String forged = "evil\" outcome=\"ok\nforged\tline\u0007\\";

        String text = new Line("getRealm", forged, "c", null, Outcome.TOOL_ERROR, 1, "s").text();

        assertEquals(1, text.lines().count(), text);
        assertTrue(text.contains("realm=\"evil\\\" outcome=\\\"ok\\nforged\\tline\\u0007\\\\\""), text);
        assertTrue(text.contains("outcome=\"tool_error\""), text);
    }

    @Test
    void longValuesAreCutAt128Characters() {
        String text = new Line("getRealm", "r".repeat(1000), "c", null, Outcome.OK, 1, "s").text();

        assertTrue(text.contains("realm=\"" + "r".repeat(128) + "\""), text);
        assertFalse(text.contains("r".repeat(129)), text);
    }

    @Test
    void sessionHashIs16HexCharacters() {
        String hash = ToolAudit.sessionHash("ZGY4Yjc3ZDYtOTVkYi00NjlhLTk5MjItNDQ5YjNkZmViNDM3");

        assertTrue(hash.matches("[0-9a-f]{16}"), hash);
        assertEquals(hash, ToolAudit.sessionHash("ZGY4Yjc3ZDYtOTVkYi00NjlhLTk5MjItNDQ5YjNkZmViNDM3"));
        assertFalse(hash.equals(ToolAudit.sessionHash("another session")), hash);
    }

    @Test
    void entriesOlderThanTenMinutesAreSwept() {
        long now = TimeUnit.MINUTES.toNanos(60);
        Map<String, Entry> entries = new ConcurrentHashMap<>();
        entries.put("old", new Entry(now - TimeUnit.MINUTES.toNanos(11), "acme", "c", null, "s"));
        entries.put("fresh", new Entry(now - TimeUnit.MINUTES.toNanos(9), "acme", "c", null, "s"));

        ToolAudit.sweep(entries, now);

        assertEquals(java.util.Set.of("fresh"), entries.keySet());
    }
}
