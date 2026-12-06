package com.opsmonitor.dashboard;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class UsageRepository {
    private final List<Usage> records;
    private final long duplicateCount;

    UsageRepository(JsonMapper mapper) throws IOException {
        try (var input = new ClassPathResource("service-usage.json").getInputStream()) {
            var raw = mapper.readValue(input, Usage[].class);
            records = Arrays.stream(raw).distinct().toList();
            duplicateCount = raw.length - records.size();
        }
    }

    List<Usage> records() { return records; }
    long duplicateCount() { return duplicateCount; }
}
