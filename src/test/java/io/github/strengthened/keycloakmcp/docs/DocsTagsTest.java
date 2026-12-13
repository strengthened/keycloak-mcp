package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsTags.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.TracerProvider;
import io.quarkiverse.mcp.server.ToolCallException;

/** A Keycloak version resolves to the release tag whose docs are served, against {@link FakeGitHub}'s tag lists. */
class DocsTagsTest {

    FakeGitHub github;
    MutableClock clock = new MutableClock();
    DocsTags tags;

    @BeforeEach
    void start() {
        github = new FakeGitHub();
        github.start();
        DocsHttp http = new DocsHttp(github.apiUrl(), github.rawUrl(), Duration.ofSeconds(5), Duration.ofSeconds(5), null,
                null, new SimpleMeterRegistry(), TracerProvider.noop().get("test"), clock);
        tags = new DocsTags(http, new ObjectMapper(), clock);
    }

    @AfterEach
    void stop() {
        github.stop();
    }

    @Test
    void aVendorSuffixIsDropped() {
        assertEquals(new Tag("26.2.5.redhat-00001", "26.2.5", true), tags.resolve("26.2.5.redhat-00001"));
    }

    @Test
    void aMissingPatchIsPatchZero() {
        assertEquals(new Tag("26.8", "26.8.0", true), tags.resolve("26.8"));
    }

    @Test
    void anUnknownPatchFallsBackToTheNewestOfTheMinorByNumber() {
        // 26.2.16 beats 26.2.9 by number, and the 26.2.20-rc1 tag is not a release
        assertEquals(new Tag("26.2.12", "26.2.16", false), tags.resolve("26.2.12"));
    }

    @Test
    void aMinorWithoutTagsFails() {
        ToolCallException e = assertThrows(ToolCallException.class, () -> tags.resolve("999.0.0-SNAPSHOT"));

        assertEquals("No Keycloak docs for version 999.0.0-SNAPSHOT: no release tag 999.0.x", e.getMessage());
    }

    @Test
    void aVersionWithoutMajorAndMinorIsNotARelease() {
        for (String version : new String[] { "nightly", "999-SNAPSHOT", "26" }) {
            ToolCallException e = assertThrows(ToolCallException.class, () -> tags.resolve(version));

            assertEquals("No Keycloak docs for version " + version + ": not a release version", e.getMessage());
        }
        assertEquals(0, github.requests().size());
    }

    @Test
    void tagListsAreCachedForOneHour() {
        tags.resolve("26.2.12");
        tags.resolve("26.2.5");
        clock.advance(Duration.ofMinutes(59));
        tags.resolve("26.2.9");
        assertEquals(1, github.requests().size());

        clock.advance(Duration.ofMinutes(2));
        tags.resolve("26.2.9");
        assertEquals(2, github.requests().size());
    }

    private DocsTags withDir(Path dir, boolean network, String... tagsInDir) {
        DocsHttp http = new DocsHttp(github.apiUrl(), github.rawUrl(), Duration.ofSeconds(5), Duration.ofSeconds(5),
                null, null, new SimpleMeterRegistry(), TracerProvider.noop().get("test"), clock);
        return new DocsTags(http, new ObjectMapper(), clock, new DocsDir(OfflineDocs.empty(dir, tagsInDir)),
                network);
    }

    @Test
    void anExactLocalTagMakesNoRequest(@TempDir Path dir) {
        assertEquals(new Tag("26.2.5", "26.2.5", true), withDir(dir, true, "26.2.5").resolve("26.2.5"));

        assertEquals(List.of(), github.requests());
    }

    @Test
    void aMissingLocalTagGoesToTheNetwork(@TempDir Path dir) {
        assertEquals(new Tag("26.2.12", "26.2.16", false), withDir(dir, true, "26.8.2").resolve("26.2.12"));

        assertEquals(1, github.requests().size());
    }

    @Test
    void withTheNetworkDownTheNewestLocalTagOfTheMinorAnswers(@TempDir Path dir) {
        DocsTags local = withDir(dir, true, "26.2.3", "26.2.5", "26.4.6");
        github.stop();

        assertEquals(new Tag("26.2.12", "26.2.5", false), local.resolve("26.2.12"));
        assertThrows(ToolCallException.class, () -> local.resolve("26.8.2"));
    }

    @Test
    void withTheNetworkOffNoRequestIsMade(@TempDir Path dir) {
        DocsTags local = withDir(dir, false, "26.2.3", "26.2.5");

        assertEquals(new Tag("26.2.5", "26.2.5", true), local.resolve("26.2.5"));
        assertEquals(new Tag("26.2.12", "26.2.5", false), local.resolve("26.2.12"));
        ToolCallException e = assertThrows(ToolCallException.class, () -> local.resolve("26.9.1"));
        assertEquals("No Keycloak docs for version 26.9.1: no release tag 26.9.x", e.getMessage());
        assertEquals(List.of(), github.requests());
    }

    @Test
    void anExpiredListIsServedWhenItsRefreshFails() {
        Tag before = tags.resolve("26.2.12");
        github.stop();
        clock.advance(Duration.ofHours(2));

        assertEquals(before, tags.resolve("26.2.12"));
        assertEquals(before, tags.resolve("26.2.12"));
        assertThrows(ToolCallException.class, () -> tags.resolve("26.8.2"));
    }

    @Test
    void theRefreshIsTriedAgainOnceTheHostIsNotHeldDown() {
        tags.resolve("26.2.12");
        github.stop();
        clock.advance(Duration.ofHours(2));
        tags.resolve("26.2.12");
        github.restart();
        github.reset();

        tags.resolve("26.2.12");
        assertEquals(0, github.requests().size());
        clock.advance(Duration.ofSeconds(61));
        tags.resolve("26.2.12");
        assertEquals(1, github.requests().size());
        tags.resolve("26.2.12");
        assertEquals(1, github.requests().size());
    }

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-30T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
