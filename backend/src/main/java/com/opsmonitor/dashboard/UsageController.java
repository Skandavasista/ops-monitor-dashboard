package com.opsmonitor.dashboard;

import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class UsageController {
    private final UsageService usage;

    UsageController(UsageService usage) { this.usage = usage; }

    @GetMapping("/services")
    UsageService.Catalog services() { return usage.catalog(); }

    @GetMapping("/usage")
    List<Usage> usage(@RequestParam(required = false) String service,
                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                      @RequestParam(required = false) String search) {
        return usage.filter(service, from, to, search);
    }

    @GetMapping("/dashboard")
    UsageService.Dashboard dashboard(@RequestParam(required = false) String service,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                     @RequestParam(required = false) String search) {
        return usage.dashboard(service, from, to, search);
    }
}
