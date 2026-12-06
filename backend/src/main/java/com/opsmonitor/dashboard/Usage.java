package com.opsmonitor.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Usage(LocalDate date, String service, String region, long requests,
                    long errors, Integer p95_ms, BigDecimal cost_usd) {}
