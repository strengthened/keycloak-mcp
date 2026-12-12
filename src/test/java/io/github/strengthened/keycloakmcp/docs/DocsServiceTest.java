package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.docs.DocsTagsTest.MutableClock;
import io.github.strengthened.keycloakmcp.service.RealmService;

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
}
