package com.opsmonitor.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class UsageService {
    private final UsageRepository repository;

    UsageService(UsageRepository repository) {
        this.repository = repository;
    }

    record Catalog(List<String> services, LocalDate from, LocalDate to, Quality quality) {}
    record Quality(long exactDuplicatesRemoved, List<Usage> missingLatency, List<Usage> negativeCosts,
                   List<Usage> unresolvedLabels, List<Gap> missingServiceDays) {}
    record Gap(String service, LocalDate date) {}
    record Metrics(Double errorRate, Double averageDailyP95, BigDecimal netCost, long errors) {}
    record Insight(String service, Metrics previous, Metrics recent,
                   boolean errorRateWorsened, boolean latencyWorsened) {}
    record Dashboard(Metrics metrics, String topErrorService, String slowestService,
                     String topCostService, List<Insight> insights) {}

    Catalog catalog() {
        var rows = repository.records();
        var from = rows.stream().map(Usage::date).min(LocalDate::compareTo).orElseThrow();
        var to = rows.stream().map(Usage::date).max(LocalDate::compareTo).orElseThrow();
        var groups = rows.stream().collect(Collectors.groupingBy(Usage::service));
        var unresolved = rows.stream().filter(row -> groups.keySet().stream()
                .anyMatch(label -> !label.equals(row.service()) && label.equalsIgnoreCase(row.service())
                        && groups.get(label).size() > groups.get(row.service()).size())).toList();
        var unresolvedServices = unresolved.stream().map(Usage::service).collect(Collectors.toSet());
        var services = groups.keySet().stream().sorted(String.CASE_INSENSITIVE_ORDER
                .thenComparing(Comparator.naturalOrder())).toList();
        var gaps = services.stream().filter(service -> !unresolvedServices.contains(service))
                .flatMap(service -> {
                    var observed = groups.get(service).stream().map(Usage::date).collect(Collectors.toSet());
                    return from.datesUntil(to.plusDays(1)).filter(date -> !observed.contains(date))
                            .map(date -> new Gap(service, date));
                }).toList();
        return new Catalog(services, from, to, new Quality(repository.duplicateCount(),
                rows.stream().filter(row -> row.p95_ms() == null).toList(),
                rows.stream().filter(row -> row.cost_usd().signum() < 0).toList(), unresolved, gaps));
    }

    List<Usage> filter(String service, LocalDate from, LocalDate to, String search) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date must precede or equal end date");
        }
        var query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return repository.records().stream()
                .filter(row -> service == null || service.isBlank() || service.equals(row.service()))
                .filter(row -> from == null || !row.date().isBefore(from))
                .filter(row -> to == null || !row.date().isAfter(to))
                .filter(row -> row.service().toLowerCase(Locale.ROOT).contains(query)
                        || row.region().toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    Dashboard dashboard(String service, LocalDate from, LocalDate to, String search) {
        var rows = filter(service, from, to, search);
        var groups = rows.stream().collect(Collectors.groupingBy(Usage::service, java.util.TreeMap::new,
                Collectors.toList()));
        var end = to == null ? catalog().to() : to;
        var insights = new ArrayList<Insight>();
        String topErrors = null, slowest = null, topCost = null;
        long mostErrors = -1;
        double highestLatency = -1;
        BigDecimal highestCost = null;
        for (var entry : groups.entrySet()) {
            var name = entry.getKey();
            var metrics = metrics(entry.getValue());
            if (metrics.errors() > mostErrors) {
                mostErrors = metrics.errors();
                topErrors = name;
            }
            if (metrics.averageDailyP95() != null && metrics.averageDailyP95() > highestLatency) {
                highestLatency = metrics.averageDailyP95();
                slowest = name;
            }
            if (highestCost == null || metrics.netCost().compareTo(highestCost) > 0) {
                highestCost = metrics.netCost();
                topCost = name;
            }
            if (end.toEpochDay() >= LocalDate.MIN.toEpochDay() + 13
                    && (from == null || !from.isAfter(end.minusDays(13)))) {
                var insight = compare(name, entry.getValue(), end);
                if (insight.errorRateWorsened() || insight.latencyWorsened()) insights.add(insight);
            }
        }
        return new Dashboard(metrics(rows), topErrors, slowest, topCost, List.copyOf(insights));
    }

    static Metrics metrics(List<Usage> rows) {
        long requests = rows.stream().mapToLong(Usage::requests).sum();
        long errors = rows.stream().mapToLong(Usage::errors).sum();
        var latency = rows.stream().map(Usage::p95_ms).filter(Objects::nonNull)
                .mapToInt(Integer::intValue).average();
        return new Metrics(requests == 0 ? null : (double) errors / requests,
                latency.isPresent() ? latency.getAsDouble() : null,
                rows.stream().map(Usage::cost_usd).reduce(BigDecimal.ZERO, BigDecimal::add), errors);
    }

    private static Insight compare(String service, List<Usage> rows, LocalDate end) {
        var boundary = end.minusDays(6);
        var previous = rows.stream().filter(row -> !row.date().isBefore(end.minusDays(13))
                && row.date().isBefore(boundary)).toList();
        var recent = rows.stream().filter(row -> !row.date().isBefore(boundary)
                && !row.date().isAfter(end)).toList();
        var before = metrics(previous);
        var after = metrics(recent);
        boolean errorRise = days(previous, false) >= 5 && days(recent, false) >= 5
                && before.errorRate() != null && after.errorRate() != null
                && after.errorRate() - before.errorRate() >= 0.005;
        boolean latencyRise = days(previous, true) >= 5 && days(recent, true) >= 5
                && before.averageDailyP95() > 0
                && after.averageDailyP95() >= before.averageDailyP95() * 1.20;
        return new Insight(service, before, after, errorRise, latencyRise);
    }

    private static long days(List<Usage> rows, boolean latency) {
        return rows.stream().filter(row -> !latency || row.p95_ms() != null)
                .map(Usage::date).distinct().count();
    }
}
