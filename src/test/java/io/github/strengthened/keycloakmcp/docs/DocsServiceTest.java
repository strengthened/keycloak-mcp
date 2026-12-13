package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsTagsTest.MutableClock;
import io.github.strengthened.keycloakmcp.service.RealmService;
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
            docs.tags = new DocsTags(http, new ObjectMapper());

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
