package com.opsmonitor.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class UsageApiTests {
    @Autowired UsageService service;
    @Autowired WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void configureMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void removesOnlyExactDuplicateAndRetainsUnresolvedLabel() {
        var catalog = service.catalog();
        assertEquals(1, catalog.quality().exactDuplicatesRemoved());
        assertEquals(240, service.filter(null, null, null, null).size());
        assertEquals(9, catalog.services().size());
        assertEquals("Payments-API", catalog.quality().unresolvedLabels().get(0).service());
        assertEquals(List.of(new UsageService.Gap("web-gateway", LocalDate.parse("2026-10-19"))),
                catalog.quality().missingServiceDays());
    }

    @Test
    void excludesNullLatencyAndKeepsSignedCostsAndWeightedRate() {
        var date = LocalDate.parse("2026-10-01");
        var metrics = UsageService.metrics(List.of(
                new Usage(date, "a", "r", 100, 10, null, new BigDecimal("-1.75")),
                new Usage(date, "b", "r", 900, 9, 50, new BigDecimal("5.00"))));
        assertEquals(0.019, metrics.errorRate(), 1e-12);
        assertEquals(50.0, metrics.averageDailyP95());
        assertEquals(new BigDecimal("3.25"), metrics.netCost());
        assertNull(UsageService.metrics(List.of()).averageDailyP95());
    }

    @Test
    void combinesExactServiceWithInclusiveDatesAndInsensitiveSearch() {
        var date = LocalDate.parse("2026-10-19");
        var rows = service.filter("Payments-API", date, date, "SOUTH");
        assertEquals(1, rows.size());
        assertEquals("Payments-API", rows.get(0).service());
        assertTrue(service.filter("Payments-API", date, date, "eu-west").isEmpty());
    }

    @Test
    void returnsCatalogAndUsageWithNullableLatency() throws Exception {
        mvc.perform(get("/api/services")).andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-10-01"))
                .andExpect(jsonPath("$.quality.negativeCosts[0].cost_usd").value(-130.28));
        mvc.perform(get("/api/usage").param("service", "auth-api").param("from", "2026-10-15")
                .param("to", "2026-10-15").param("search", "AP-SOUTH"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].p95_ms").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void computesSearchDeteriorationAndRequiresWindowCoverage() throws Exception {
        mvc.perform(get("/api/dashboard").param("service", "search"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.insights[0].service").value("search"))
                .andExpect(jsonPath("$.insights[0].errorRateWorsened").value(true))
                .andExpect(jsonPath("$.insights[0].latencyWorsened").value(true))
                .andExpect(jsonPath("$.insights[0].recent.averageDailyP95").value(
                        org.hamcrest.Matchers.closeTo(1058.71, 0.01)));
        mvc.perform(get("/api/dashboard").param("service", "search").param("from", "2026-10-25"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.insights").isEmpty());
    }

    @Test
    void rejectsInvalidAndReversedDates() throws Exception {
        mvc.perform(get("/api/usage").param("from", "bad")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard").param("from", "2026-10-20").param("to", "2026-10-01"))
                .andExpect(status().isBadRequest());
    }
}
