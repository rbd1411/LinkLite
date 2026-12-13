package com.thenriquedb.url_shortener;

import com.thenriquedb.url_shortener.services.ManagedLinkService;
import com.thenriquedb.url_shortener.shared.exceptions.BusinessException;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink.Routes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class ManagedLinkTests {
    @Autowired ManagedLinkService service;
    @Autowired MongoTemplate mongo;
    final String owner = UUID.randomUUID().toString();
    final Routes routes = new Routes("https://example.com/first", null, null, null, null);

    @AfterEach
    void cleanup() {
        service.list(owner).forEach(link -> mongo.remove(link));
    }

    private ManagedLink create(Integer uses) {
        return service.create(owner, new ManagedLinkService.Create(routes, null, uses));
    }

    @Test
    void previewDoesNotSpendAndOnlyOneConcurrentVisitSucceeds() throws Exception {
        var link = create(1);
        assertEquals(1, service.preview(link.getId()).getRemainingUses());
        assertEquals(1, service.preview(link.getId()).getRemainingUses());
        var gate = new CyclicBarrier(8);
        var attempts = new ArrayList<Future<ManagedLink>>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) attempts.add(pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return service.consume(link.getId());
            }));
            int successes = 0;
            for (var attempt : attempts) if (attempt.get(15, TimeUnit.SECONDS) != null) successes++;
            assertEquals(1, successes);
        }
        assertEquals(0, service.preview(link.getId()).getRemainingUses());
        assertThrows(BusinessException.class, () -> service.edit(link.getId(), owner, routes));
    }

    @Test
    void editingPreservesIdAndRemainingVisitsAndRequiresOwner() {
        var link = create(2);
        var changed = new Routes("https://example.com/second", null, null, null, null);
        assertNotNull(service.consume(link.getId()));
        assertThrows(BusinessException.class, () -> service.edit(link.getId(), "other", changed));
        var edited = service.edit(link.getId(), owner, changed);
        assertEquals(link.getId(), edited.getId());
        assertEquals(1, edited.getRemainingUses());
        assertEquals(changed, service.consume(link.getId()).getRoutes());
        assertNull(service.consume(link.getId()));
    }

    @Test
    void preLaunchOverridesDeviceAndMissingDeviceFallsBack() {
        var now = LocalDateTime.now();
        var rule = new Routes("desktop", "android", "ios", now, "soon");
        assertEquals("soon", rule.destination("Android", now.minusSeconds(1)));
        assertEquals("android", rule.destination("Android", now));
        assertEquals("ios", rule.destination("iPhone", now));
        assertEquals("desktop", rule.destination("Windows", now));
        assertEquals(routes.url(), routes.destination("iPad", now));
    }

    @Test
    void invalidLimitsDestinationsAndDatesAreRejected() {
        assertThrows(BusinessException.class, () -> create(0));
        assertThrows(BusinessException.class, () -> create(10001));
        assertThrows(BusinessException.class, () -> service.create(owner, new ManagedLinkService.Create(
                new Routes(routes.url(), "invalid", null, null, null), null, null)));
        assertThrows(BusinessException.class, () -> service.create(owner,
                new ManagedLinkService.Create(routes, LocalDateTime.now().minusMinutes(1), 1)));
    }
}
