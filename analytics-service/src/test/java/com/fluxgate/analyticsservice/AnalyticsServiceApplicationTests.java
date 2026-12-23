package com.fluxgate.analyticsservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AnalyticsServiceApplicationTests extends AbstractAnalyticsTest {

    @Test
    void startsAndReportsHealthy() throws Exception {
        var response = get("/actuator/health", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }
}
