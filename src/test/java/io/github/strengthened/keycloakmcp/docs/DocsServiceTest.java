package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsTagsTest.MutableClock;
import io.github.strengthened.keycloakmcp.service.RealmService;
import io.github.strengthened.keycloakmcp.model.DocPage;
import io.github.strengthened.keycloakmcp.model.DocTopics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.TracerProvider;

class DocsServiceTest {

    @Test
    void theConnectedVersionIsCachedForTenMinutes() {
        MutableClock clock = new MutableClock();
        int[] reads = { 0 };
        DocsService docs = new DocsService();
        docs.clock = clock;
        docs.realms = new RealmService() {
            @Override
            public String version() {
                return "26.8." + ++reads[0];
            }
        };

        assertEquals("26.8.1", docs.connectedVersion());
        clock.advance(DocsService.VERSION_TTL.minusSeconds(1));
        assertEquals("26.8.1", docs.connectedVersion());
        clock.advance(Duration.ofSeconds(1));
        assertEquals("26.8.2", docs.connectedVersion());
        assertEquals(2, reads[0]);
    }

    private DocsService service(FakeGitHub github, Path dir, boolean network) {
        Duration timeout = Duration.ofSeconds(5);
        DocsHttp http = new DocsHttp(github.apiUrl(), github.rawUrl(), timeout, timeout, null, null,
                new SimpleMeterRegistry(), TracerProvider.noop().get("test"));
        DocsDir local = new DocsDir(dir);
        DocsService docs = new DocsService();
        docs.config = (DocsConfig) Proxy.newProxyInstance(DocsConfig.class.getClassLoader(),
                new Class<?>[] { DocsConfig.class }, (proxy, method, args) -> true);
        docs.http = http;
        docs.dir = local;
        docs.json = new ObjectMapper();
        docs.tags = new DocsTags(http, docs.json, Clock.systemUTC(), local, network);
        return docs;
    }

    @Test
    void aLocalTagIsReadFromTheDirectoryAndAnotherFromTheNetwork(@TempDir Path root) throws IOException {
        FakeGitHub github = new FakeGitHub();
        github.start();
        try {
            DocsService docs = service(github, OfflineDocs.build(root, "26.8.2"), true);

            DocTopics local = docs.listDocs(null, "26.8.2");
            DocPage page = docs.doc("documentation/server_admin/topics/authentication/flows.adoc", "26.8.2", 0);

            assertEquals("26.8.2", local.docsTag());
            assertEquals(Files.readString(Path.of("src/test/resources/fake-github/raw/26.8.2/documentation/server_admin/"
                    + "topics/authentication/flows.adoc")), page.content());
            assertEquals(List.of(), github.requests());

            assertEquals("26.4.6", docs.listDocs(null, "26.4.6").docsTag());
            assertEquals(List.of("/api/git/matching-refs/tags/26.4.", "/api/git/trees/26.4.6:docs?recursive=1"),
                    github.requests());
        } finally {
            github.stop();
        }
    }

    @Test
    void withTheNetworkOffAMissingPatchUsesTheNewestLocalTag(@TempDir Path root) {
        FakeGitHub github = new FakeGitHub();
        github.start();
        try {
            DocTopics topics = service(github, OfflineDocs.build(root, "26.8.2"), false).listDocs(null, "26.8.9");

            assertEquals("26.8.2", topics.docsTag());
            assertFalse(topics.exactMatch());
            assertEquals(List.of(), github.requests());
        } finally {
            github.stop();
        }
    }

    @Test
    void serverVersionStaysOffTheNetworkWhileTheDocsHostIsDown() {
        FakeGitHub github = new FakeGitHub();
        github.start();
        try {
            github.stall();
            Duration timeout = Duration.ofMillis(300);
            DocsHttp http = new DocsHttp(github.apiUrl(), github.rawUrl(), timeout, timeout, null, null,
                    new SimpleMeterRegistry(), TracerProvider.noop().get("test"));
            DocsService docs = new DocsService();
            docs.config = (DocsConfig) Proxy.newProxyInstance(DocsConfig.class.getClassLoader(),
                    new Class<?>[] { DocsConfig.class }, (proxy, method, args) -> true);
            docs.tags = new DocsTags(http, new ObjectMapper(), Clock.systemUTC(), new DocsDir((Path) null), true);

            assertNull(docs.serverVersion("26.8.2").docsTag());
            assertEquals(1, github.requests().size());

            long start = System.nanoTime();
            assertNull(docs.serverVersion("26.8.2").docsTag());

            assertEquals(1, github.requests().size());
            assertTrue(System.nanoTime() - start < timeout.toNanos() / 2, "the second call waited for the host");
        } finally {
            github.stop();
        }
    }
}
