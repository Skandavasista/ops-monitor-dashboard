# Ops Monitor

A service-health dashboard for the SafeAI take-home assignment. It shows reliability, latency, and spend for the bundled October 2026 dataset. Service and date filters and service or region search drive the KPI cards, performance charts, alerts, and sortable usage table.

## Startup

Install a Java 17 JDK and Node.js 22.12+ with npm. Use a supported Node.js LTS release. Put Java and npm on your PATH and leave TCP ports **5173** (Vite) and **8080** (Spring Boot) free. First-time setup needs access to npm and Maven repositories. Run from the repository root on Windows or Linux.

```sh
npm start
```

After Spring Boot reports that it has started, open http://localhost:5173. Vite proxies `/api` to Spring Boot on port 8080. The launcher runs `npm ci` when there is no recorded frontend install, the dependency manifests or Node ABI change, or the Vite executable is missing. Subsequent launches reuse the recorded install. If local dependencies are damaged, run `npm --prefix frontend ci` to restore them.

Press Ctrl+C to stop both applications. If Windows displays `Terminate batch job (Y/N)?`, enter `Y` to return to the prompt.

### Checks

| Check | Command from the repository root |
| --- | --- |
| Backend tests, Windows | `.\backend\mvnw.cmd -f backend/pom.xml test` |
| Backend tests, Linux | `sh backend/mvnw -f backend/pom.xml test` |
| Frontend build | `npm --prefix frontend run build` |
| API smoke check | `curl http://localhost:8080/api/dashboard?service=search` |

## Architecture

The Java 17 Spring Boot controller validates and binds query parameters. The service shares one Java Streams filter across usage and dashboard endpoints and owns metrics and alert rules. The repository loads the bundled JSON once using Jackson and keeps the deduplicated records in memory. React fetches filtered data through Vite's API proxy and renders Recharts charts, Lucide icons, and a sortable usage table.

| GET endpoint | Result |
| --- | --- |
| `/api/services` | Exact service labels, source date bounds, and dataset-wide quality findings |
| `/api/usage` | Filtered daily source records after exact deduplication |
| `/api/dashboard` | Metrics, service drill-downs, and worsening-service alerts |

The last two endpoints accept optional `service` (case-sensitive exact label), `from` and `to` (inclusive ISO dates), and `search` (case-insensitive substring of service or region). Malformed or reversed dates return HTTP 400. Error rates are fractions in the API.

## Data quality

The file contains 241 rows dated October 1–30, 2026, with nine exact service labels and four regions. The dashboard uses 240 rows after removing the identical October 12 payments-api duplicate. The remaining eight regular service labels are auth-api, ledger, media-resize, notifications, payments-api, reports, search, and web-gateway.

- October 5 media-resize and October 15 auth-api have null p95 readings. They stay null and are excluded from latency averages.
- October 9 search has a signed cost of −$130.28. Net cost includes it. It could represent a credit, which is unconfirmed.
- October 19 Payments-API remains an unresolved service label, separate from payments-api, and contributes to aggregate KPIs. The web-gateway record is missing that day. Its relationship to the unresolved record is unknown.
- Every row has all seven fields. No numeric values besides the signed cost are negative, and no error count exceeds its request count.

## Calculations and verification

Weighted error rate divides total errors by total requests. Average daily p95 is the arithmetic mean of available daily p95 readings, with equal weight per row. Net cost sums signed amounts using Java BigDecimal.

The source JSON was independently deduplicated and aggregated, and its results matched the live API.

| Full-dataset KPI | Verified result |
| --- | --- |
| Weighted error rate | 168,255 errors / 44,817,354 requests = 0.3754% |
| Average daily p95 | 70,178 ms / 238 readings = 294.87 ms |
| Net cost | $16,730.00 |

For Search, October 17–23 versus October 24–30 yielded 0.84% → 2.70% weighted error rate and 330.86 → 1,058.71 ms average daily p95.

Alerts compare the final seven calendar days in the selected range with the prior seven. The end defaults to the dataset's latest date. Each metric needs five days of usable data per window. The thresholds are a rise of at least 0.5 percentage points in weighted error rate or at least 20% in average daily p95. These are fixed heuristics. The coverage check allows some missing days and performs no traffic-volume or seasonality adjustment.

### Test results

- Manual functional testing reported by the author: **10/10 passed**. Coverage included service and date filters, KPI updates, alerts, service and region search, reset, charts, data-quality warnings, empty results, and mobile responsiveness.
- Spring Boot JUnit and MockMvc: **7 passed**, 0 failures, 0 errors, 0 skipped.
- React production build: passed. Vite emitted a bundle-size warning for the approximately 645 kB minified JavaScript chunk.
- Windows startup passed from a fresh local clone of the workspace snapshot. The first run installed dependencies and served all three endpoints through Vite. The second run reused the frontend install. Ctrl+C released ports 5173 and 8080 on both runs. The Windows batch prompt required `Y` to return to the terminal. Linux runtime verification remains open.

## Limitations and future improvement

The app loads a static dataset into memory and serves it through a local development setup. The alerts use fixed thresholds and coverage rules. The latency KPI summarizes the available daily p95 readings.

Future improvement: ingest request latency histograms to calculate percentiles across services and date ranges.


### Future improvements

With more time, I would introduce configurable service-specific alert thresholds and historical performance baselines. The current implementation compares consecutive seven-day periods using predefined thresholds. Service-specific baselines would improve alert accuracy and help operations teams prioritize meaningful performance deterioration while reducing false positives.
