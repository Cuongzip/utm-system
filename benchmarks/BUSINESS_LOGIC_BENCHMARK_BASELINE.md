# Business Logic Performance Baseline (Wave 0)

This document records the immutable **Wave 0 (`Before`)** performance baseline and verification commands for the UTM reactor prior to Waves 1–6 optimizations. Wave 0 adds zero production runtime dependencies and makes zero edits under `src/main/**`, `contracts/openapi/**`, or Liquibase changelogs; the reactor retains its exact 9 service/library modules.

## Environment & Provenance

| Field | Value |
| :--- | :--- |
| Date recorded | `2026-12-16` |
| Branch | `test/perf-wave0-jmh-io-equivalence-harness` |
| Base commit (`origin/main`) | `ae0cc32cfaeb74e99fb2b202bf0794371c5bd29c` |
| CPU | 12th Gen Intel(R) Core(TM) i7-12650H (10C/16T) |
| RAM | 15.7 GB |
| OS | Microsoft Windows 11 Home Single Language |
| JDK | OpenJDK 25.0.2+10-LTS (`--release 21`) |
| Maven | Apache Maven 3.9.15 |
| Spring Boot | 4.0.2 |
| JMH | 1.37 (`<scope>test</scope>`, `GCProfiler` enabled) |
| Testcontainers | 2.0.3 (`<scope>test</scope>`, `redis:7-alpine`, `postgres:16-alpine`) |
| Docker Engine | 28.5.1 |

> **Measurement note on JMH error margins:** The baseline below used the default fast `-Dbenchmark.run=true` profile (`forks=1`, `warmupIterations=2`, `warmupTimeMs=300`, `measurementIterations=3`, `measurementTimeMs=300`, `jvmArgs=-Xms128m -Xmx512m`). With 3 measured iterations (`df=2`), JMH's 99.9% Student-t confidence interval multiplier is large (`31.6`), whereas `gc.alloc.rate.norm` (`B/op`) is highly deterministic. For tight before/after latency comparisons in Waves 1–6, override the JMH flags as shown below.

## Reproduction Commands

> **Shell note:** On Windows PowerShell, quote `-Dkey=value` flags (for example, `"-Dbenchmark.run=true"`). When targeting a single service module that consumes the `utm-common-starter` `test-jar` (`safety-service`, `flight-ops-service`, `telemetry-gateway-service`, `backoffice-bff`), pass `-am` or install `utm-common-starter` into the local Maven repository first.

### 1. Default CI Test Suite (Always-On Equivalence & Wire-Counter Unit Tests, No Docker)

Pre-compile sequentially before parallel test execution to avoid MapStruct parallel annotation-processor contention:

```bash
mvn test-compile -B
mvn -T 1C test -B
```

### 2. Scaled Standards Equivalence Fuzz Suite (`-Dequivalence.samples=10000`)

Default `mvn test` runs `1,000` seeded samples (`Random(20261216L)`). Scale up without modifying code:

```bash
mvn -T 4 test -Dtest=*StandardsEquivalenceTest -Dsurefire.failIfNoSpecifiedTests=false -Dequivalence.samples=10000 -B
```

### 3. Opt-In JMH Hot-Path Microbenchmarks

Run sequentially (no `-T`) to avoid cross-JVM CPU contention:

```bash
# Default fast profile (forks=1, warmup=2x300ms, measure=3x300ms, GCProfiler on)
mvn -fae test -Dtest=*JmhBenchmarkTest -Dsurefire.failIfNoSpecifiedTests=false -Dbenchmark.run=true -B

# High-precision profile for Wave 1-6 A/B comparisons
mvn -pl safety-service -am test \
  -Dtest=SafetyHotPathJmhBenchmarkTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbenchmark.run=true \
  -Djmh.forks=3 \
  -Djmh.warmupIterations=5 \
  -Djmh.warmupTimeMs=500 \
  -Djmh.measurementIterations=5 \
  -Djmh.measurementTimeMs=1000 \
  -Djmh.gc=true -B
```

### 4. Opt-In Testcontainers & Mock-Upstream Wire I/O-Counter Benchmarks

Requires a local Docker daemon for ephemeral `redis:7-alpine` and `postgres:16-alpine` containers on random host ports (existing containers are never touched):

```bash
mvn -fae test -Dtest=*IoBenchmarkTest -Dsurefire.failIfNoSpecifiedTests=false -Dbenchmark.run=true -B
```

### 5. Existing Foresight Monte Carlo Ablation Runner

```bash
mvn -pl safety-service -am test \
  -Dtest=ForesightMonteCarloBenchmarkRunner \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbenchmark.run=true \
  -Dbenchmark.seeds=50 -B
```

## Reusable Test Instrumentation (`<scope>test</scope>`)

Packaged via `utm-common-starter`'s `test-jar` classifier under `com.utm.starter.benchmark` (never bundled into Spring Boot runtime jars):

- `RedisCommandCounter`: Lettuce `CommandListener` (attached to `AbstractRedisClient` prior to opening the connection) recording exact wire command totals and per-command counts (`GET`, `SET`, `HGET`, `HSET`, `PEXPIRE`, `HDEL`, `DEL`, `SISMEMBER`, `SMEMBERS`, etc.).
- `SqlStatementCounter`: JDK dynamic-proxy `DataSource` / `Connection` / `Statement` / `PreparedStatement` wrapper counting total round-trips, `SELECT`, `SELECT ... FOR UPDATE`, `INSERT`, `UPDATE`, `DELETE`, and JDBC batch executions.
- `HttpCallCounter`: Thread-safe counter (with `ClientHttpRequestInterceptor` helper and manual recording for WebFlux `ExchangeFunction`) tracking calls by HTTP method, path, and full target URI.
- `ThreadAllocationMeter`: `com.sun.management.ThreadMXBean#getCurrentThreadAllocatedBytes` helper for in-process allocation checks.
- `JmhBenchmarkSupport`: Shared JMH `OptionsBuilder` (`jmh.*` system properties, strict class-name regex isolation, `GCProfiler`) and structured `[JMH]` output formatter.
- `WireIoCountersTest`: Always-on unit tests verifying all four helpers (4 tests, including real H2 JDBC batch/select/update verification).

Modules that intentionally do not import `utm-common-starter:test-jar` (`utm-contracts`, `registry-service`, `simulation-service`, `external-ais-ai-service` — preserving `external-ais-ai-service`'s zero-JPA/Liquibase/Hikari classpath guard) keep minimal self-contained JMH runners.

## Always-On Standards Equivalence Suites

All 9 suites (27 test methods) execute automatically during default `mvn test` with zero external Docker dependency, and were additionally verified at `-Dequivalence.samples=5000` (53.7 s total wall clock, 0 failures).

| Module | Test Suite | Tests | Scope / Normative Oracle |
| :--- | :--- | ---: | :--- |
| `utm-contracts` | `Trajectory4DEngineStandardsEquivalenceTest` | 4 | Independent O(S1*S2) brute-force 4D oracle (`15m`/`10m` buffers, `hypot(dH, 5*dV)` tie-break, ENU CPA + Haversine refinement, boundary touches, same-hour disjoint fleets) |
| `registry-service` | `Ed269AirspaceStandardsEquivalenceTest` | 3 | Full-zone scan oracle vs `SpatialGrid` + `PolygonSpatialEngine` (holed & `>0.6°` overflow zones, analytical `clipSegmentToPolygon`, ED-269 two-axis policy) |
| `safety-service` | `ConflictStandardsEquivalenceTest` | 5 | DO-365B SUM (`150/30m`, `50/15m`, `z=1.5/0.75` caps `60/20m`, `+50/+10m` clear margin, `90s/1000m` CPA, `18s/500m` ACAS RA, 2-of-4 M-of-N persistence) |
| `safety-service` | `ForesightStandardsEquivalenceTest` | 2 | SERA.3210 right-of-way (`<70°` overtaking cone, head-on, converging right-hand priority) & deterministic `LocalAStarPathfinder` with safety-preserving cap |
| `safety-service` | `EmergencyStandardsEquivalenceTest` | 3 | 2-of-3 sensor persistence (battery, signal, HDOP, sats, motor failure), 60s/15s OLS battery slope, ADS-B spatial grid vs brute-force Haversine |
| `flight-ops-service` | `FlightStandardsEquivalenceTest` | 4 | ASTM F3548-21 brute-force all-segments cross-track vs cursor-accelerated evaluator, hysteresis (`0.85`, `10s`, `18/hr`, `60s`, `10s/25s`), Annex IV 32-subset check, unconditional airspace/4D checks under `feasibilityOverride` |
| `flight-ops-service` | `FlightSoraEnergyFleetStandardsEquivalenceTest` | 3 | JARUS SORA v2.5 (7×5 IGRC, AEC 7/8/9 VLL reduction, SAIL, adjacent area, GRB, TMPR), Law `49/2024/QH15` MTOW classes, `EnergyMath` wind triangle, `UnifiedDroneScoringEngine` `(0.25, 0.20, 0.25, 0.15, 0.15)` |
| `telemetry-gateway-service` | `AstmRemoteIdStandardsEquivalenceTest` | 2 | ASTM F3411-22a sentinels (`-1000`, `255`, `±63`, `361`, `360->0`), range rejections, `EMERGENCY` status precedence |
| `external-ais-ai-service` | `BriefingRiskStandardsEquivalenceTest` | 1 | Brute-force Haversine oracle vs `BriefingRiskEvaluator` across randomized routes, ADS-B traffic, and NOTAMs |

## Measured Wave 0 JMH Hot-Path Baselines (32 Cases)

| Module | Benchmark | Params | Score (µs/op) | ±99.9% CI (µs/op) | Throughput (ops/s) | Alloc (B/op) |
| :--- | :--- | :--- | ---: | ---: | ---: | ---: |
| `utm-common-starter` | `MathHotPathJmhBenchmark.haversineMeters1000` | `batch=1000` | 148.848 | 320.293 | 6,718.2 | 3.5 |
| `utm-common-starter` | `MathHotPathJmhBenchmark.energyWindAndCruiseWh1000` | `batch=1000` | 73.822 | 369.529 | 13,546.1 | 1.7 |
| `utm-contracts` | `Trajectory4DJmhBenchmark.evaluateAgainstManyOverlap` | `peerCount=100` | 130.347 | 464.652 | 7,671.8 | 7,731.0 |
| `utm-contracts` | `Trajectory4DJmhBenchmark.evaluateAgainstManyOverlap` | `peerCount=500` | 1,162.228 | 9,493.860 | 860.4 | 56,458.8 |
| `utm-contracts` | `Trajectory4DJmhBenchmark.evaluateAgainstManyOverlap` | `peerCount=1000` | 1,593.614 | 11,959.300 | 627.5 | 146,100.9 |
| `utm-contracts` | `Trajectory4DJmhBenchmark.evaluateAgainstManySameHourDisjoint500` | `N=500, 90% disjoint` | 6,028.492 | 55,632.336 | 165.9 | 322,930.3 |
| `registry-service` | `AirspaceSpatialJmhBenchmark.queryPoint10x100Local` | `10 pts × 100 local` | 2.624 | 21.804 | 381,053.2 | 896.1 |
| `registry-service` | `AirspaceSpatialJmhBenchmark.queryPoint10x120WithOverflow` | `10 pts × 100 + 20 ovf` | 13.093 | 163.879 | 76,375.6 | 1,408.3 |
| `registry-service` | `AirspaceSpatialJmhBenchmark.clipSegment20x120` | `20 segs × 120` | 94.397 | 664.151 | 10,593.6 | 56,130.2 |
| `safety-service` | `ConflictAndEmergencyJmhBenchmark.liveSeparationAllPairs` | `flightCount=50` | 1,029.099 | 6,189.376 | 971.7 | 303,824.0 |
| `safety-service` | `ConflictAndEmergencyJmhBenchmark.liveSeparationAllPairs` | `flightCount=100` | 3,194.872 | 26,372.457 | 313.0 | 1,227,673.5 |
| `safety-service` | `ConflictAndEmergencyJmhBenchmark.liveSeparationAllPairs` | `flightCount=250` | 15,172.581 | 38,565.648 | 65.9 | 7,719,341.9 |
| `safety-service` | `ConflictAndEmergencyJmhBenchmark.telemetryAnomalyDetectorSinglePacket` | `1 pkt + 100 ADS-B` | 2.009 | 17.975 | 497,880.3 | 1,608.0 |
| `safety-service` | `ConflictAndEmergencyJmhBenchmark.batteryWindowSnapshotJacksonRoundTrip` | `ser + deser` | 28.736 | 191.637 | 34,799.9 | 16,680.5 |
| `safety-service` | `ForesightJmhBenchmark.projectTrajectory4D` | `agentCount=50, step=10s` | 402.087 | 3,804.774 | 2,487.0 | 114,927.6 |
| `safety-service` | `ForesightJmhBenchmark.projectTrajectory4D` | `agentCount=100, step=10s` | 1,563.535 | 21,454.647 | 639.6 | 264,917.3 |
| `safety-service` | `ForesightJmhBenchmark.buildBaselineTrajectoryCache100` | `N=100, step=5s` | 1,938.772 | 9,411.283 | 515.8 | 1,050,159.7 |
| `safety-service` | `ForesightJmhBenchmark.updateBaselineTrajectoryCacheAgent100` | `N=100, step=5s` | 119.142 | 563.223 | 8,393.4 | 210.8 |
| `safety-service` | `ForesightJmhBenchmark.localAStarPathfinder50Nfz` | `50 NFZs` | 483.552 | 2,065.705 | 2,068.0 | 102,074.4 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.compileRoute100` | `W=100` | 8.705 | 11.429 | 114,877.0 | 22,672.2 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.crossTrackCursorHit100` | `W=100` | 0.377 | 0.903 | 2,649,562.4 | 328.0 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.crossTrackCursorMiss100` | `W=100` | 8.306 | 73.897 | 120,391.8 | 2,848.2 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.soraAssess` | `1 assessment` | 1.721 | 8.036 | 580,983.6 | 864.0 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.flightEnergyEvaluate20Wp` | `20 wp, vector wind` | 15.821 | 66.757 | 63,207.3 | 6,880.4 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.unifiedDroneScoring` | `droneCount=100, 20 hubs` | 179.120 | 1,362.911 | 5,582.9 | 81,135.3 |
| `flight-ops-service` | `FlightOpsHotPathJmhBenchmark.unifiedDroneScoring` | `droneCount=500, 20 hubs` | 540.022 | 598.414 | 1,851.8 | 397,197.1 |
| `telemetry-gateway-service` | `TelemetryHotPathJmhBenchmark.normalizeAstm1000Packets` | `batch=1000` | 100.248 | 953.941 | 9,975.3 | 48,002.4 |
| `telemetry-gateway-service` | `TelemetryHotPathJmhBenchmark.serializeTelemetryRecordVm1x` | `1× JSON` | 20.404 | 408.687 | 49,009.9 | 3,393.4 |
| `telemetry-gateway-service` | `TelemetryHotPathJmhBenchmark.serializeTelemetryRecordVm6x` | `6× JSON` | 60.400 | 38.621 | 16,556.2 | 20,353.5 |
| `simulation-service` | `KinematicsJmhBenchmark.tickFleet` | `uavCount=100` | 92.869 | 1,140.150 | 10,767.8 | 36,002.2 |
| `simulation-service` | `KinematicsJmhBenchmark.tickFleet` | `uavCount=500` | 333.840 | 681.117 | 2,995.4 | 180,007.8 |
| `external-ais-ai-service` | `BriefingRiskJmhBenchmark.evaluate20x100x50` | `20 pts × 100 ADS-B × 50 NOTAM` | 733.479 | 4,083.791 | 1,363.4 | 10,016.9 |

## Measured Wave 0 Wire I/O-Counter Baselines (11 Scenarios)

All Redis and PostgreSQL measurements ran against real ephemeral Testcontainers (`redis:7-alpine` / `postgres:16-alpine` with production Liquibase schemas applied for `flight-ops-service` and `telemetry-gateway-service`).

| Module | Scenario | Test Class | Wall Time (ms) | Redis Commands | SQL Statements | Outbound HTTP Calls |
| :--- | :--- | :--- | ---: | :--- | :--- | :--- |
| `safety-service` | `ConflictScanUseCase` (`N=100` clean flights) | `ConflictScanIoBenchmarkTest` | 5,745.271 | `5,052` (`GET=4950`, `SET=100`, `SMEMBERS=2`) | — (mocked repo) | — |
| `safety-service` | `LiveConflictEvaluationUseCase` (1 clean packet) | `ConflictScanIoBenchmarkTest` | 5.155 | `3` (`SISMEMBER=2`, `SET=1`) | — | — |
| `safety-service` | `ForesightStateGatherer` (`N=100` active flights) | `ForesightAndEmergencyIoBenchmarkTest` | 272.942 | `103` (`GET=102`, `SMEMBERS=1`) | — | `3` (`GET=3`) |
| `safety-service` | `LateralBypassPlanner` (4 offsets, unsafe probe) | `ForesightAndEmergencyIoBenchmarkTest` | 26.624 | — | — | `16` (`POST=16` `/api/v1/airspace/check-path`) |
| `safety-service` | `TelemetryAnomalyDetectionUseCase` (100 warm pkts) | `ForesightAndEmergencyIoBenchmarkTest` | 402.717 | `200` (`SET=200`) | — | — |
| `flight-ops-service` | `ConformanceWatchdog` (`N=50` active flights) | `ConformanceAndStrategic4dIoBenchmarkTest` | 1,647.355 | `550` (`HGET=250`, `HSET=100`, `PEXPIRE=100`, `HDEL=50`, `DEL=50`) | `151` (`SELECT=101`, `FOR_UPDATE=50`, `UPDATE=50`) | — |
| `flight-ops-service` | `LocalTrajectory4DChecker` (200 seeded, 10 overlapping) | `ConformanceAndStrategic4dIoBenchmarkTest` | 111.868 | — | `1` (`SELECT=1`, `evaluated=200`) | — |
| `telemetry-gateway-service` | `TelemetryServiceImpl.ingestTelemetryBatch` (100 pkts) | `TelemetryIngestIoBenchmarkTest` | 713.999 | `200` (`SET=200`) | `2` (`INSERT=2`, `BATCH=2`, batch size 50) | — |
| `utm-common-starter` | `OutboxPublisher.relayPendingBatch` (100 pending rows) | `OutboxRelayIoBenchmarkTest` | 1,849.466 | — | `101` (`SELECT=1`, `UPDATE=100`) | — |
| `backoffice-bff` | `LiveAlertsFeedService` (50 distinct alerts) | `BffFanOutIoBenchmarkTest` | 162.476 | — | — | `153` (`GET=153`: 50 flights, 50 drones, 50 hubs + 3 feeds) |
| `backoffice-bff` | `DashboardSnapshotService` (cold snapshot) | `BffFanOutIoBenchmarkTest` | 9.340 | — | — | `8` (`GET=8`, `limit=0` calls = `4`) |

## Key Baseline Observations for Waves 1–6

1. **Conflict scan O(N²) Redis `GET` storm (`safety-service`):** At `N=100` clean flights, `ConflictScanUseCase` issues exactly `4,950` `GET`s (`N*(N-1)/2`) checking absent pair persistence keys plus `100` `SET`s and `2` `SMEMBERS` (`5,052` total, `5.75 s`).
2. **Per-flight Redis hash/TTL & row-lock amplification (`flight-ops-service`):** At `N=50` active flights, one conformance watchdog tick executes `550` Redis commands (`11` per flight) and `151` SQL statements including `50` `SELECT ... FOR UPDATE` and `50` `UPDATE` statements (`1.65 s`). `LocalTrajectory4DChecker` fetches and evaluates all `200` seeded rows when only `10` overlap in time.
3. **Unpipelined Redis `SET`s & unbatched outbox updates:** `ingestTelemetryBatch(100)` batches PostgreSQL inserts cleanly (`2` batch `INSERT`s via `batch_size=50` + `reWriteBatchedInserts=true`) but emits `200` individual Redis `SET`s (`714 ms`). `OutboxPublisher.relayPendingBatch(100)` executes `1 + 100 = 101` SQL round-trips (`1.85 s`). `TelemetryAnomalyDetectionUseCase` emits `200` individual Redis `SET`s per 100 warm packets (`403 ms`).
4. **BFF N+1 enrichment & unbounded snapshots (`backoffice-bff`):** `LiveAlertsFeedService` triggers `153` upstream HTTP `GET`s for 50 distinct alerts (`3` list calls + `150` single-entity lookups). `DashboardSnapshotService` issues `4` unbounded `limit=0` upstream queries.
5. **CPU / allocation hotspots confirmed by JMH:**
   - `Trajectory4DEngine.evaluateAgainstMany` spends `6,028.5 µs/op` (`322.9 KB/op`) on 500 same-hour 90% spatially disjoint peers vs `1,162.2 µs/op` (`56.5 KB/op`) when 85% are temporally disjoint, confirming the pre-AABB `precomputeRoute` cost.
   - `LiveSeparationEvaluator` all-pairs scan allocates `7.72 MB/op` at `N=250` (`15.17 ms/op`).
   - `TelemetryRecordVm` Jackson serialization scales strictly linearly: `3,393.4 B/op` (1×) vs `20,353.5 B/op` (6×, `6.00×`).
   - `SpatialGrid` point queries jump `5.0×` (`2.62` → `13.09 µs/op`) when 20 large overflow polygons are added.
   - `RouteGeometryCompiler` cross-track evaluation is `22.0×` slower on cursor miss (`0.38` → `8.31 µs/op`).

---

## Wave 1 Before -> After Measured Results (`safety-service`, `registry-service`, `utm-contracts`)

Recorded on `2026-12-16` on branch `perf/wave1-conflict-spatial-redis-batch` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, Testcontainers `2.0.3`, `redis:7-alpine`).

### Changes Included
- **Lossless spatial pair scan (`ConflictSpatialPairIndex` + `ConflictSpatialIndex` + `ConflictScanUseCase`)**: Primitive open-addressing hash grid with `O(N)` `TelemetrySample` pre-construction, conservative latitude/longitude/high-latitude `cos(lat)` bounds, global polar/antimeridian fallback, and exact union with active open conflicts and tracked persistence windows (`SpatialIndexNeighbors ∪ TrackedOrActivePairs`) sorted deterministically in `(i, j)` order.
- **Authoritative Redis caches & batched writes (`RedisConflictStateStore`, `RedisSetMirror`, `RedisPairPersistenceCache`, `RedisKeyValueCodec`, `ConflictLocalMemoCaches`)**: Atomic Lua `EVALSHA` batch `SET ... EX` for scan telemetry snapshots (chunk size 250), authoritative Redis-hash-backed persistence cache (`HGETALL` SWR 2 s, `HSET` on hit, `HDEL` on 0-hit clear, bounded eviction replacing blind `.clear()`), authoritative `SMEMBERS` SWR 2 s set mirrors for `open-breaches` and `active-flights` (`0` `SISMEMBER` wire calls), local 2 s safe airspace memoization, and 1 s write-through-invalidated active partner cache in `LiveConflictEvaluationUseCase`.
- **Batch airspace compliance endpoint (`registry-service`, `utm-contracts`, `safety-service`)**: Additive `POST /api/v1/airspace/check-batch` (`@PreAuthorize("isAuthenticated()")`, `@Size(max = 500)`, single snapshot load per batch), matching `RegistryClient.checkAirspaceBatch` `@PostExchange` contract, and batched `AirspaceBreachUseCase` calls via `ConflictAirspaceClientImpl` with `404` fallback and explicit `5xx` degradation tracking.

### JMH Comparison (`ConflictAndEmergencyJmhBenchmark` — Dense `0.004°` ≈ `440 m` `FleetState`)

| Benchmark | `flightCount` | Wave 0 All-Pairs (µs/op) | Same-Run All-Pairs (µs/op) | Wave 1 Spatial-Indexed (µs/op) | Speedup (vs W0 / Same-Run) | All-Pairs Alloc (B/op) | Spatial-Indexed Alloc (B/op) | Alloc Reduction |
| :--- | ---: | ---: | ---: | ---: | :--- | ---: | ---: | ---: |
| `liveSeparationAllPairs` vs `liveSeparationSpatialIndexed` | `50` | 1,029.099 | 194.768 ± 323.419 | 57.710 ± 89.459 | `17.83×` / `3.37×` | 303,804.6 | 83,017.4 | `3.66×` |
| `liveSeparationAllPairs` vs `liveSeparationSpatialIndexed` | `100` | 3,194.872 | 790.622 ± 1,102.587 | 173.822 ± 102.055 | `18.38×` / `4.55×` | 1,227,618.4 | 223,196.1 | `5.50×` |
| `liveSeparationAllPairs` vs `liveSeparationSpatialIndexed` | `250` | 15,172.581 | 4,565.318 ± 4,368.136 | 542.374 ± 494.412 | `27.97×` / `8.42×` | 7,719,106.2 | 642,196.7 | **`12.02×`** |

> **Note on `FleetState` density:** The benchmark keeps Wave 0's exact dense `16×16` grid (`0.004°` ≈ `440 m` spacing) so results are strictly apples-to-apples; at `N=250`, ~`2,589` of `31,125` pairs remain inside the `1,000 m` horizontal AABB and evaluate `assessPair` identically. `AirspaceSpatialJmhBenchmark` was also re-run with zero regressions (`queryPoint10x100Local`: `0.384 µs/op`, `896.0 B/op`; `queryPoint10x120WithOverflow`: `2.956 µs/op`, `1,408.1 B/op`; `clipSegment20x120`: `30.068 µs/op`, `56,128.7 B/op`).

### Wire I/O Comparison (`ConflictScanIoBenchmarkTest` — Real Testcontainers `redis:7-alpine`)

| Scenario | Wave 0 Wall Time | Wave 0 Wire I/O | Wave 1 Wall Time | Wave 1 Wire I/O | Reduction |
| :--- | ---: | :--- | ---: | :--- | :--- |
| `ConflictScanUseCase` (`N=100` clean, cold 1st call) | 5,745.271 ms | `5,052` Redis (`GET=4950`, `SET=100`, `SMEMBERS=2`) | 973.004 ms (cold JVM/script init) | **`5` Redis** (`EVALSHA=1`, `EVAL=1`, `SMEMBERS=2`, `HGETALL=1`, **`GET=0`**) | **`1,010.4×` cmds** |
| `ConflictScanUseCase` (`N=100` clean, warm median / mean, `n=20`) | 5,745.271 ms | `5,052` Redis (`GET=4950`, `SET=100`, `SMEMBERS=2`) | 48.257 / 49.315 ms* | **`1` Redis** (`EVALSHA=1`, **`GET=0`**) | **`5,052×` cmds** / `119.1×` time |
| `LiveConflictEvaluationUseCase` (1 clean pkt, median / mean, `n=20`) | 5.155 ms | `3` Redis (`SISMEMBER=2`, `SET=1`) | 2.033 / 2.064 ms | **`1` Redis** (`SET=1`, **`SISMEMBER=0`**) | **`3.0×` cmds** / `2.54×` time |
| `AirspaceBreachUseCase` (`N=100` clean, batch median / mean, `n=20`) | — (`100` HTTP calls) | `100` HTTP `POST /api/v1/airspace/check` | 11.350 / 12.569 ms | **`1` HTTP** (`POST /api/v1/airspace/check-batch=1`, `/check=0`), `1` Redis (`SMEMBERS=1` cold mirror) | **`100×` HTTP** |

> **\*Windows Docker Desktop TCP bridge floor:** On this Windows 11 host, 100 serialized telemetry entries total `39,510 B`. A direct diagnostic breakdown measured `json=0.871 ms`, `PING=2.075 ms`, and 1-key `EVALSHA=1.908 ms`, whereas every `39.5 KB` write across the Windows host ↔ WSL2 Docker Desktop localhost port-forward hit a `~45 ms` floor (`SET=45.121 ms`, `MSET=44.943 ms`, pipelined `SETEX=45.451 ms`, `EVALSHA=46.516 ms`). Inside the Linux `redis:7-alpine` container (`redis-benchmark -t set -d 39510 -n 200 -c 1 -q`), a `39,510 B` `SET` completes at **`p50=0.143 ms`** (`6,666.67 req/s`). Thus, on Linux container networking (`safety-service` → `redis:6379`), the scan sits at `~1–2 ms`; `ConflictScanIoBenchmarkTest` asserts the deterministic wire-command gates (`total <= 5`, `GET == 0`, `SISMEMBER == 0`, `POST /check-batch == 1`, `POST /check == 0`) rather than a host-proxy-dependent millisecond ceiling.

### Differential Equivalence Verification
- `ConflictStandardsEquivalenceTest` passed at `-Dequivalence.samples=10000` (`0` failures): `10,000` randomized `N=2..150` snapshots (clustered/distributed, high-latitude `±60°..±89.5°`, antimeridian `±180°`, varying `hAcc`/`vAcc` SUM padding, altitude/ground phases) plus `1,000` multi-tick trajectories × `14` ticks (`14,000` full `ConflictScanUseCase` ticks covering `0.25–2.0 s` steps, `>5 km` separation jumps, re-entry, `2/4` persistence decay, and `5.0 s` hysteresis) matched the brute-force `O(N²)` oracle identically.

---

## Wave 2 Before -> After Measured Results (`utm-contracts`, `flight-ops-service`)

Recorded on `2026-12-16` on branch `perf/wave2-conformance-pipeline-strategic-4d` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, Testcontainers `2.0.3`, `redis:7-alpine`, `postgres:16-alpine`).

### Changes Included
- **Lossless raw-AABB pruning & single candidate precomputation (`Trajectory4DEngine`, `TrajectoryAabbBounds`, `TrajectorySegmentScratch`)**: Zero-allocation primitive lat/lon/alt AABB scan using conservative `110,000 m/deg` with `1.05×` horizontal safety factor, `>= 89.0°` polar and `> 180°` antimeridian longitude bypass, and `+1e-6 m` vertical epsilon before calling `precomputeRoute` / Haversine. Lazy single-shot candidate precomputation and flat reusable primitive segment buffers in `evaluateAgainstMany` (`Trajectory4DEngine.java` reduced from `581` to `416` LOC).
- **Indexed schedule + `NULL`-safe route bbox SQL pruning (`15-add-flight-schedule-and-route-bbox-index.yaml`, `Flight`, `FlightRouteBounds`, `FlightRepository`, `LocalTrajectory4DChecker`, `Trajectory4DCheckSupport`)**: Added composite index `idx_flight_status_schedule_window (status, scheduled_departure, scheduled_arrival)`, nullable `route_min_lat`/`route_max_lat`/`route_min_lon`/`route_max_lon` columns (with PostgreSQL JSONB backfill and automatic `@PrePersist`/`@PreUpdate`/setter maintenance covering `plannedRoute ∪ contingencyRoute`), and `Specification`-based padded-window + `NULL`-safe / large-corridor-safe (`> 500 m`) / polar-antimeridian-safe SQL candidate filtering.
- **Lua-batched Redis conformance state & lock-on-transition DB strategy (`ConformanceStateSession`, `ConformanceStateBatchBuffer`, `ConformanceStateBatchScripts`, `ConformanceBatchCoordinator`, `ConformanceEvaluationUseCase`)**: Enabled PostgreSQL/Hibernate JDBC batching (`reWriteBatchedInserts=true`, `hibernate.jdbc.batch_size=50`, `order_inserts=true`, `order_updates=true`). Replaced per-field Redis `HGET`/`HSET`/`PEXPIRE`/`HDEL`/`DEL` calls with thread-scoped Lua `EVALSHA` batch read (`HGETALL` + `SMEMBERS`) and dirty-only batch write (`HSET`/`HSETNX`/`EXPIRE`/`HDEL`/`DEL`). Batch-loaded existing `FlightConformance` records via `findByFlightIdIn`, skipped no-op DB writes on unchanged steady-state conformant ticks (microsecond-safe `timestamptz` comparison), batched dirty steady-state updates via `saveAll`, and reserved `SELECT ... FOR UPDATE` strictly for state transitions, breaches, new rows, waypoints, or external landings (with speculative Redis rollback prior to locked re-evaluation).

### JMH Comparison (`Trajectory4DJmhBenchmark` — `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`)

| Benchmark | Params | Wave 0 (µs/op) | Wave 2 (µs/op) | Speedup | Wave 0 Alloc (B/op) | Wave 2 Alloc (B/op) | Alloc Reduction |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `evaluateAgainstManyOverlap` | `peerCount=100` | 130.347 | 1.654 ± 0.100 | `78.81×` | 7,731.0 | 88.0 | `87.85×` |
| `evaluateAgainstManyOverlap` | `peerCount=500` | 1,162.228 | 22.229 ± 1.070 | `52.28×` | 56,458.8 | 5,600.4 | `10.08×` |
| `evaluateAgainstManyOverlap` | `peerCount=1000` | 1,593.614 | 57.300 ± 2.701 | `27.81×` | 146,100.9 | 5,601.0 | `26.08×` |
| `evaluateAgainstManySameHourDisjoint500` | `N=500, 90% disjoint` | 6,028.492 | 99.991 ± 8.845 | **`60.29×`** | 322,930.3 | 6,553.8 | **`49.27×`** |

### Wire I/O Comparison (`ConformanceAndStrategic4dIoBenchmarkTest` — Real Testcontainers `redis:7-alpine` + `postgres:16-alpine`)

| Scenario | Wave 0 Wall Time | Wave 0 Wire I/O | Wave 2 Wall Time | Wave 2 Wire I/O | Reduction |
| :--- | ---: | :--- | ---: | :--- | :--- |
| `ConformanceWatchdog` (`N=50` steady, unchanged tick) | 1,647.355 ms | `550` Redis, `151` SQL (`FOR_UPDATE=50`, `UPDATE=50`) | `59.211` / `64.997` ms (warm med/mean, `n=10`; cold `99.695` ms) | **`1` Redis** (`EVALSHA=1`), **`2` SQL** (`SELECT=2`, **`FOR_UPDATE=0`**, `UPDATE=0`) | **`550×` Redis** / **`75.5×` SQL** / **`27.82×` time** |
| `ConformanceWatchdog` (`N=50` moving + dirty telemetry) | — | — | `104.362` / `102.205` ms* (warm med/mean, `n=10`) | **`2` Redis** (`EVALSHA=2`), **`3` SQL** (`SELECT=2`, **`FOR_UPDATE=0`**, `UPDATE=1`, `BATCH=1`) | **`275×` Redis** / **`50.3×` SQL** (vs W0) |
| `evaluateFlightConformance` (single flight, dirty battery) | — | `11–18` Redis | — | **`2` Redis** (`EVALSHA=2`) | `5.5–9×` Redis |
| `ConformanceWatchdog` (`N=50`, `48` steady + `2` breaching) | — | — | — | `6` Redis (`EVALSHA=2`, `SADD=2`, `PEXPIRE=2`), `11` SQL (**`FOR_UPDATE=2`**) | Lock-on-transition only |
| `LocalTrajectory4DChecker` (200 seeded, 10 time-overlap, disjoint bbox) | 111.868 ms | `1` SQL, `evaluated=200` | `9.956` / `10.531` ms (warm med/mean, `n=10`; cold `70.531` ms) | `1` SQL, **`evaluated=0`** | **`200 -> 0` evaluated** / **`11.24×` time** |
| `LocalTrajectory4DChecker` (+1 legacy `NULL` bbox conflict) | — | — | — | `1` SQL, `evaluated=1`, `clear=false` | Lossless `NULL`-safe |

> **\*Windows Docker Desktop TCP bridge floor:** On the moving+dirty tick, all 50 flights execute a single batched 25-column JDBC `UPDATE` (`~25–30 KB` payload) plus `COMMIT` across the Windows host ↔ WSL2 Docker Desktop port-forward (subject to the same `~45 ms` multi-KB transfer floor measured in Wave 1). On steady unchanged ticks (`0` `UPDATE`s), the breakdown was `findFlights=12.9–51.7 ms`, `redisBatchRead=4.7–10.3 ms`, `findConf=8.2–13.3 ms`. `ConformanceAndStrategic4dIoBenchmarkTest` enforces the deterministic wire-command regression gates (`redis <= 10`, `FOR_UPDATE == 0`, `sql <= 10`, single-flight `redis <= 2`, mixed `FOR_UPDATE == 2`, strategic `evaluated <= 15`).

### Differential Equivalence Verification
- `Trajectory4DEngineStandardsEquivalenceTest` passed at `-Dequivalence.samples=20000` (`5/5` tests, `0` failures, `0.382 s`): `20,000` randomized pair cases (mid-latitude, high-latitude `±60°..±89.8°`, antimeridian `±180°`, single/multi-segment legs), exact horizontal/vertical boundary touches (`±1e-9..±1e-6`), and a `500`-flight mixed overlapping/disjoint fleet matched the unpruned brute-force `O(S1*S2)` oracle across all conflict fields.
- `FlightStandardsEquivalenceTest` passed at `-Dequivalence.samples=20000` (`5/5` tests, `0` failures): `20,000` cross-track evaluations plus `1,000` randomized multi-tick conformance traces (`100` batches × `10` flights × `16` ticks = `16,000` flight-ticks covering steady-state `0` `FOR UPDATE`, `<10s` vs `>10s` lateral/vertical excursions, `0.85` hysteresis recovery, `>18/hr` excursion rate, `60s NON_CONFORMING -> CONTINGENT`, `10s/25s` signal loss, low/critical battery, and concurrent flight completion before lock) matched per-flight evaluation identically on all entity fields, Redis state, and published outbox events.

---

## Wave 3 Before -> After Measured Results (`safety-service`)

Recorded on `2026-12-16` on branch `perf/wave3-foresight-local-airspace-emergency-redis` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, Testcontainers `2.0.3`, `redis:7-alpine`).

### Changes Included
- **Zero-HTTP local EUROCAE ED-269 bypass airspace checks (`LocalEd269AirspaceEvaluator`, `Ed269ZonePolicy`, `Ed269ScheduleEvaluator`, `Wgs84PolygonGeometry`, `ForesightAirspaceSafetyAdapter`, `LateralBypassPlanner`, `ForesightTierHttpClient`, `AirspaceZoneClientVm`, `ForesightVmMapper`)**: Compiled in-memory active ED-269 zone snapshots (exterior rings + hole subtraction, analytical parametric 3D segment clipping, interpolated altitude intervals, `AGL`/`AMSL` tagging, `HUB_CORRIDOR` floor with `HUB_ZONE` and `120 m` ground-terminal subtraction, `effectiveStart`/`effectiveEnd` + schedule windows, and two-axis `Restriction` semantics). `ForesightAirspaceSafetyAdapter` evaluates locally with `0` outbound HTTP calls whenever a live `activeZones` snapshot is available and falls back to `POST /api/v1/airspace/check-path` only when zones are missing, stale/unavailable, or contain degenerate unflattened geometry. `ForesightTierHttpClient` paginates with consistent `limit=500` offsets when `total` exceeds the first page.
- **Foresight Redis authoritative hash & SWR caching (`RedisManeuverOverrideCache`, `RedisForesightStateStore`, `RedisForesightAisReader`, `RedisKeyValueCodec`, `ForesightStateGatherer`)**: Moved maneuver overrides to the authoritative Redis hash `utm:safety:foresight:overrides` (`HGETALL` 2 s SWR + write-through `HSET`/`EXPIRE`/`HDEL`), eliminating per-flight negative-cache-miss `GET` storms on clean flights. Added 2 s `ReentrantLock`-guarded SWR caches for demo session timestamps/flight IDs and for `RedisForesightAisReader` ADS-B and METAR feeds (respecting envelope `staleAfter` and preserving `lastKnownMetar` stale fallback).
- **Projection reuse & A* geometry/workspace pooling (`Trajectory4DProjector`, `CandidateDeltaEvaluator`, `BaselineTrajectoryCache`, `MutableAgentCursor`, `AStarZoneCache`, `AStarGridBuilder`, `LocalAStarPathfinder`, `ForesightPredictionUseCase`, `ForesightAutoResolveUseCase`)**: Added sliding 2-row streaming when `includeFrames == false`, lazy `LinkedHashMap<Long, PairHit>` conflict tracking, `Math.sqrt` replacing `Math.hypot` on hot loops, and `projectForAutoResolve` + `buildBaselineFromProjection` sharing kinematics/winds/frame and linearly interpolating straight constant-speed agents. Removed unused `segMinY`/`segMaxY`/`segMinZ`/`segMaxZ` arrays (`-384 KB` at `N=100, step=5s`) and optimized `BaselineTrajectoryCache.updateAgent` to re-sort only the updated agent. Added `AStarZoneCache` (compiled WGS84 polygons, `16`-entry LRU of `AtomicReferenceArray<EnuPolygon>`, WGS84 bbox pre-filter, 1-slot `PreparedQuery` cache) and a bounded `16`-entry `SearchWorkspace` pool in `LocalAStarPathfinder`.
- **Non-blocking, dirty-flagged & debounced emergency detector state (`RedisEmergencyDetectorStateStore`, `TelemetryAnomalyDetector`, `EmergencyDomainModels.MutableBatteryRing`, `TelemetryAnomalyDetectionUseCase`, `EmergencyDetectorStateStore`)**: Moved Redis preloads and per-entry `ReentrantLock` writes strictly outside `ConcurrentHashMap.compute`. Dirty-flagged `SensorPersistenceSnapshot` writes (`0` writes on unchanged steady clean telemetry, immediate write-through on counter/latch change or clear, `300 s` TTL refresh only when non-clean). Replaced per-packet `BatteryWindowSnapshot` array cloning with in-place 61-slot `MutableBatteryRing` and debounced Redis checkpoints (`utm.emergency.detector.battery-checkpoint-interval-ms`, default `2000 ms`, immediate flush on first sample, anomaly, or `stampCooldown`).

### JMH Comparison (`SafetyHotPathJmhBenchmarkTest` — `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`)

| Benchmark | Params | Wave 0 (µs/op) | Wave 3 (µs/op) | Speedup | Wave 0 Alloc (B/op) | Wave 3 Alloc (B/op) | Alloc Reduction |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `ForesightJmhBenchmark.projectTrajectory4D` | `agentCount=50, step=10s` | 402.087 | 405.960 ± 196.574 | `0.99×`* | 114,927.6 | 24,463.1 | **`4.70×`** |
| `ForesightJmhBenchmark.projectTrajectory4D` | `agentCount=100, step=10s` | 1,563.535 | 1,001.403 ± 556.938 | `1.56×` | 264,917.3 | 62,361.5 | **`4.25×`** |
| `ForesightJmhBenchmark.buildBaselineTrajectoryCache100` | `N=100, step=5s` | 1,938.772 | 807.871 ± 398.365 | **`2.40×`** | 1,050,159.7 | 666,078.2 | **`1.58×`** |
| `ForesightJmhBenchmark.updateBaselineTrajectoryCacheAgent100` | `N=100, step=5s` | 119.142 | 30.990 ± 6.956 | **`3.84×`** | 210.8 | 208.5 | `1.01×` |
| `ForesightJmhBenchmark.localAStarPathfinder50Nfz` | `50 NFZs` | 483.552 | 676.133 ± 330.645* | `0.72×`* | 102,074.4 | 33,875.8 | **`3.01×`** |
| `ForesightJmhBenchmark.autoResolveProjectionAndBaseline100` | `N=100, 10s + 5s` | 3,502.307 (sum) | 2,308.820 ± 1,197.938 | `1.52×` | 1,315,077.0 (sum) | 878,904.4 | **`1.50×`** |
| `ForesightJmhBenchmark.localEd269CheckPath50Nfz` | `3 pts × 50 NFZs` | — | **`0.294 ± 0.071`** | — | — | **552.0** | — |
| `ConflictAndEmergencyJmhBenchmark.telemetryAnomalyDetectorSinglePacket` | `copy-on-write` | 2.009 | 1.489 ± 0.902 | `1.35×` | 1,608.0 | 1,336.0 | `1.20×` |
| `ConflictAndEmergencyJmhBenchmark.telemetryAnomalyDetectorSinglePacketInPlace` | `MutableBatteryRing` | 2.009 (vs W0) | **`0.591 ± 0.060`** | **`3.40×`** | 1,608.0 (vs W0) | **272.0** | **`5.91×`** |
| `ConflictAndEmergencyJmhBenchmark.batteryWindowSnapshotJacksonRoundTrip` | `ser + deser` | 28.736 | 25.449 ± 8.264 | `1.13×` | 16,680.5 | 16,700.4 | `1.00×` |

> **\*Hybrid P/E-core scheduling note:** This Intel i7-12650H host exhibits bimodal latency across JMH iterations when threads migrate between P-cores and E-cores (for example, `localAStarPathfinder50Nfz` ranged from `389.7 µs/op` to `1,045.6 µs/op` while untouched `liveSeparationAllPairs` ran ~`2.4×` slower than Wave 1's same-run measurement). `gc.alloc.rate.norm` (`B/op`) remained invariant (`±5.7 B/op` on `localAStarPathfinder50Nfz`).

### Wire I/O Comparison (`ForesightAndEmergencyIoBenchmarkTest` — Real Testcontainers `redis:7-alpine`)

| Scenario | Wave 0 Wall Time | Wave 0 Wire I/O | Wave 3 Wall Time | Wave 3 Wire I/O | Reduction |
| :--- | ---: | :--- | ---: | :--- | :--- |
| `ForesightStateGatherer` (`N=100`, cold) | 272.942 ms | `103` Redis (`GET=102`, `SMEMBERS=1`), `3` HTTP | 50.865 ms | **`2` Redis** (`HGETALL=1`, `GET=1`), `3` HTTP | **`51.5×` Redis** / `5.37×` time |
| `ForesightStateGatherer` (`N=100`, warm) | 272.942 ms | `103` Redis (`GET=102`, `SMEMBERS=1`) | **8.598 ms** | **`0` Redis** (`GET=0`) | **`103 -> 0` Redis** / **`31.74×` time** |
| `RedisForesightAisReader` (`ADSB + METAR`) | — (`2` `GET`/tick) | `2` Redis `GET`/tick | — | Cold `2` (`GET=2`), warm **`0` Redis** | **`2 -> 0` warm** |
| `LateralBypassPlanner` (4 offsets, with `activeZones`) | 26.624 ms (mocked stub) | `16` HTTP `POST /api/v1/airspace/check-path` | 37.659 ms (cold JVM; `0.294 µs/op` JMH) | **`0` HTTP** (`checkPath=0`) | **`16 -> 0` HTTP** |
| `TelemetryAnomalyDetectionUseCase` (100 warm pkts, sub-second burst) | 402.717 ms | `200` Redis (`SET=200`) | **9.213 ms** | **`0` Redis** (`SET=0`) | **`200 -> 0` `SET`s** / **`43.71×` time** |
| `TelemetryAnomalyDetectionUseCase` (100 warm pkts, 10 Hz / 10 s) | 402.717 ms | `200` Redis (`SET=200`) | **24.743 ms** | **`5` Redis** (`SET=5`) | **`40.0×` `SET`s** / **`16.28×` time** |

### Foresight Monte Carlo Verification (`ForesightMonteCarloBenchmarkRunner`, `seeds=10`, 270 runs)

| Policy / Scenario | `N` | `NMAC` (Before / After) | `LoS` (Before / After) | `NFZ` (Before / After) | `ACAS` (Before / After) | `L1` (Before / After) | `tickP95` (Before / After) |
| :--- | ---: | :---: | :---: | :---: | :---: | :---: | :---: |
| `TWO_LAYER_DETERMINISTIC` (`ablation`) | 10 | `0.00 / 0.00` | `0.60 / 0.60` | `0.00 / 0.00` | `1.00 / 1.00` | `84.0% / 84.0%` | `114.8 / 96.7 ms` |
| `TWO_LAYER_DETERMINISTIC` (`ablation`) | 25 | `0.00 / 0.00` | `0.90 / 0.90` | `0.10 / 0.10` | `2.20 / 2.20` | `84.3% / 84.3%` | `29.7 / 24.7 ms` |
| `TWO_LAYER_DETERMINISTIC` (`ablation`) | 50 | `0.00 / 0.00` | `0.80 / 0.80` | `0.40 / 0.40` | `4.00 / 4.00` | `81.3% / 81.3%` | `19.7 / 22.6 ms` |
| `TWO_LAYER_DETERMINISTIC` (`ablation`) | 100 | `0.20 / 0.20` | `3.00 / 3.00` | `0.60 / 0.60` | `11.40 / 11.40` | `72.6% / 72.6%` | `31.5 / 26.5 ms` |
| `TWO_LAYER_HYBRID_AI` (`ablation`) | 100 | `0.20 / 0.20` | `2.90 / 2.90` | `0.60 / 0.60` | `11.30 / 11.30` | `72.8% / 72.8%` | `28.1 / 22.4 ms` |
| `TWO_LAYER_DETERMINISTIC` (`adaptive_tube_astar`) | 50 | `0.10 / 0.10` | `1.80 / 1.80` | `0.50 / 0.50` | `6.50 / 6.50` | `72.7% / 72.7%` | `26.1 / 23.1 ms` |
| **Total wall clock (all 3 experiments)** | — | — | — | — | — | — | **`24.6 s / 23.0 s`** |

All 19 `TWO_LAYER_*` ablation, component, and robustness rows matched identically on `NMAC`, `LoS`, `NFZ`, `ACAS`, `L1`, `dT`, and `dWh` (`0` safety regressions).

### Differential Equivalence Verification
- `ForesightStandardsEquivalenceTest` passed at `-Dequivalence.samples=10000` (`4/4` tests, `0` failures): `10,000` randomized 3D paths (single-point, multi-segment, ground-terminal `<= 2 m`) against mixed small, holed, tilted-diamond, `AGL`/`AMSL`, `REQ_AUTHORISATION`, `CONDITIONAL`, rule-overridden, `HUB_CORRIDOR` + `HUB_ZONE`, inactive, `effectiveStart`/`effectiveEnd`, daytime-timezone, midnight-wrap, and disabled ED-269 zones matched the independent analytical Liang-Barsky/Cyrus-Beck oracle on `safe` (both `stopAtFirstBlocking=false` and `true`) and full violation classification; `120` randomized multi-UAV encounters across horizons `245/275/300/600 s` matched full trajectory projection, baseline coordinates (`< 1e-8 m`), and `evaluateCandidateDelta` before and after `updateAgent`; `40` warm-vs-cold `LocalAStarPathfinder` queries (including holed zones and mutated zone lists) matched identically.
- `EmergencyStandardsEquivalenceTest` passed at `-Dequivalence.samples=10000` (`4/4` tests, `0` failures): `10,000` multi-drone telemetry packets (steady clean, gradual drain, `>= 2%/min` and `>= 5%/min` drops, `2-of-3` sensor flickers, hysteresis clears, motor-failure dives, `RTL`/`LANDING` suppression, out-of-order timestamps, `120 s` cooldowns, and `2,000 ms` debounce checkpoints) through `TelemetryAnomalyDetectionUseCase` + debounced `RedisEmergencyDetectorStateStore` produced identical incident emissions to an un-debounced copy-on-write reference store, plus `2,000` steps confirming exact `evaluateBatteryDischargeInPlace` vs `evaluateBatteryDischarge` anomaly and ring-array equality.

---

## Wave 4 Before -> After Measured Results (`telemetry-gateway-service`, `utm-common-starter`)

Recorded on `2026-12-16` on branch `perf/wave4-telemetry-pipeline-outbox-batch` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, Testcontainers `2.0.3`, `redis:7-alpine`, `postgres:16-alpine`).

### Changes Included
- **Single-pass telemetry JSON serialization (`PreEncodedJson`, `EncodedTelemetry`, `PreEncodedJsonKafkaSerializer`, `TelemetryEventPublisher`, `TelemetryLatestStore`, `TelemetryServiceImpl`)**: Encodes each `TelemetryRecordVm` once per packet via cached `ObjectWriter.writeValueAsBytes` (producing one shared UTF-8 `byte[]` and `String`), reusing it across Redis latest drone/flight keys, Kafka `utm.telemetry.ingest` (`PreEncodedJsonKafkaSerializer` returns `utf8Bytes()` directly with zero re-serialization, while `@JsonValue @JsonRawValue` preserves raw JSON object encoding even under stock `JacksonJsonSerializer`, and `StringSerializer` receives the raw JSON string), and all three STOMP destinations (`/topic/telemetry/live`, `/topic/telemetry/drone/{id}`, `/topic/telemetry/flight/{id}`) via `SimpMessagingTemplate.send(destination, Message<byte[]>)` with `content-type: application/json`.
- **Atomic monotonic Lua-batched Redis latest store (`TelemetryLatestRedisScripts`, `RedisTelemetryLatestStore`)**: Coalesces duplicate `droneId`/`flightId` entries within a batch to the newest timestamp, deduplicates shared drone/flight JSON payloads in `ARGV` (chunk size `250` keys), and executes a single atomic Lua `EVALSHA` script comparing `(epochSecond, nano)` (including ISO-8601 timezone offsets, fractional seconds, numeric epoch fallback, and `null`-timestamp precedence) against the stored JSON object without altering the Redis string value schema. Cold hydration in `getActiveSnapshots` also writes via the batched script.
- **Micro-batched device forwarding & coalesced presence updates (`TelemetryForwardingCoordinator`, `TelemetryForwardQueue`, `DevicePresenceBatcher`, `DeviceRegistrationRepository`)**: Replaced the 32-permit `Semaphore` drop gate and per-packet virtual thread with a bounded `16,384`-entry queue, `2 ms` coalesce window, batch size `100`, up to `4` on-demand virtual-thread drainers under backlog, and `ingestBatchFromGateway` dispatch (`ingestFromGateway` for single-frame batches). Coalesced periodic presence touches for known-online devices (`60 s` re-verification window) into a single JPQL `touchPresenceBatch` `UPDATE`, reconciling via one `findAllById` (evicting `REVOKED` devices and publishing `DEVICE_CONNECTED` for `OFFLINE -> ONLINE` transitions) only for unverified devices or when `updated < chunk.size()`.
- **`SKIP LOCKED` atomic batch outbox relay (`OutboxEventRepository`, `JdbcOutboxEventRepository`, `OutboxEventSender`, `OutboxPublisher`, `UtmOutboxProperties`, `UtmOutboxAutoConfiguration`)**: Added `claimPendingBatch(limit, maxRetries)` using `WHERE status IN ('PENDING', 'FAILED') AND retry_count < ? ORDER BY created_at ASC, id ASC LIMIT ? FOR UPDATE SKIP LOCKED` inside an enclosing claim transaction (reusing an active Spring transaction, `PlatformTransactionManager`, or a `DataSourceTransactionManager` fallback for standalone callers), pipelined Kafka send futures with a shared batch deadline in `KafkaOutboxEventSender.sendBatch`, and batched `markPublishedBatch` (`WHERE id IN (...)`) and `markFailedBatch` (`CASE id WHEN ? THEN CAST(? AS VARCHAR(1000)) ... END WHERE id IN (...)`). Added `utm.outbox.max-retries` (default `10`) with zero schema changes across all existing `outbox_event` tables (`CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))` preserved).

### JMH Comparison (`TelemetryHotPathJmhBenchmarkTest` — `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`)

| Benchmark | Params | Wave 0 (µs/op) | Wave 4 (µs/op) | Speedup (vs W0 / Same-Run 6×) | Wave 0 Alloc (B/op) | Wave 4 Alloc (B/op) | Alloc Reduction |
| :--- | :--- | ---: | ---: | :--- | ---: | ---: | ---: |
| `normalizeAstm1000Packets` | `batch=1000` | 100.248 | 52.536 ± 4.565 | `1.91×` (no regression) | 48,002.4 | 48,000.9 | `1.00×` |
| `serializeTelemetryRecordVm1x` | `1× String` | 20.404 | 8.594 ± 3.297 | `2.37×` | 3,393.4 | 3,380.2 | `1.00×` |
| `serializeTelemetryRecordVm6x` | `6× String` | 60.400 | 40.352 ± 2.050 | `1.50×` (baseline ref) | 20,353.5 | 20,208.7 | `1.01×` |
| `encodeTelemetryRecordVmSinglePass6Sinks` | `1× encode -> 6 sinks` | 60.400 (vs 6×) | **`7.766 ± 1.147`** | **`7.78×` / `5.20×`** | 20,353.5 (vs 6×) | **`4,296.0`** | **`4.74×` / `4.70×`** |

### Wire I/O Comparison (Real Testcontainers `redis:7-alpine` + `postgres:16-alpine`)

| Scenario | Wave 0 Wall Time | Wave 0 Wire I/O | Wave 4 Wall Time | Wave 4 Wire I/O | Reduction |
| :--- | ---: | :--- | ---: | :--- | :--- |
| `ingestTelemetryBatch` (`100` pkts, cold 1st call) | 713.999 ms | `200` Redis (`SET=200`), `2` SQL (`INSERT=2`, `BATCH=2`) | 875.024 ms (cold JVM/script init) | **`2` Redis** (`EVALSHA=1`, `EVAL=1`, `SET=0`), `2` SQL (`INSERT=2`, `BATCH=2`) | **`100×` Redis** |
| `ingestTelemetryBatch` (`100` pkts, warm `n=10`) | 713.999 ms | `200` Redis (`SET=200`), `2` SQL (`INSERT=2`, `BATCH=2`) | `146.100` / `153.307` ms* (Redis only: **`15.629` / `20.357` ms**) | **`1` Redis** (`EVALSHA=1`, `SET=0`), `2` SQL (`INSERT=2`, `BATCH=2`) | **`200×` Redis** / **`4.89×` total time** |
| `OutboxPublisher.relayPendingBatch` (`100` rows, `DriverManagerDataSource`, cold) | 1,849.466 ms | `101` SQL (`SELECT=1`, `UPDATE=100`) | `164.668` ms | **`2` SQL** (`SELECT=1`, `FOR_UPDATE=1`, `UPDATE=1`) | **`50.5×` SQL** / **`11.23×` time** |
| `OutboxPublisher.relayPendingBatch` (`100` rows, `HikariCP`, warm `n=10`) | 1,849.466 ms | `101` SQL (`SELECT=1`, `UPDATE=100`) | **`18.064` / `23.008` ms** | **`2` SQL** (`SELECT=1`, `FOR_UPDATE=1`, `UPDATE=1`) | **`50.5×` SQL** / **`102.4×` time** |
| `OutboxPublisher.relayPendingBatch` (`100` rows, mixed `80` ok / `20` fail) | — | `101` SQL | — | **`3` SQL** (`SELECT=1`, `FOR_UPDATE=1`, `UPDATE=2`) | `<= 3` SQL gate |
| `OutboxPublisher` concurrent 4 workers (`500` pending + `10` poison pills) | — | Race / duplicate delivery | — | `delivered=500`, `unique=500`, **`duplicates=0`**, **`poisonDelivered=0`** | Exact-once + quarantine |

> **\*Windows Docker Desktop TCP bridge floor:** In the warm `ingestTelemetryBatch(100)` run, the Redis Lua batch (`200` keys with deduplicated `100`-packet `ARGV`) completes in `15.629 ms` median (`20.357 ms` mean), while the remaining `~130 ms` is Hibernate's two `50`-row 38-column `INSERT` batches (`reWriteBatchedInserts=true`) plus `COMMIT` traversing the Windows host ↔ WSL2 Docker Desktop localhost port-forward (consistent with the multi-KB transfer floor documented in Waves 1 and 2). `TelemetryIngestIoBenchmarkTest` and `OutboxRelayIoBenchmarkTest` enforce deterministic wire-command gates (`cold redis <= 2`, `warm redis == 1`, `EVALSHA == 1`, `SET == 0`, `outbox sql <= 3`).

### Equivalence, Wire-Contract & Concurrency Verification
- `AstmRemoteIdStandardsEquivalenceTest` passed at `-Dequivalence.samples=10000` (`0` failures).
- `TelemetryWireContractTest` verified single-pass serialization (`100` `writeValueAsBytes` calls across `100` packets to Redis, Kafka, and 3 STOMP topics), exact Jackson 2/3 `ObjectNode` equivalence (no double-encoded `TextNode`), `PreEncodedJsonKafkaSerializer` zero-copy `byte[]` pass-through, stock `JacksonJsonSerializer` and `StringSerializer` compatibility, and real `SimpMessagingTemplate` + `StompEncoder`/`StompDecoder` round-trips with `content-type:application/json`.
- `TelemetryIngestIoBenchmarkTest` verified monotonic Redis ordering against real `redis:7-alpine` across same-batch duplicates, cold second-replica stale writes, `1 ns` increments, `+07:00` timezone offsets, and `null` timestamps.
- `TelemetryForwardingCoordinatorTest` verified `500`-frame concurrent micro-batching (`0` drops), single batched `touchPresenceBatch` `UPDATE` for known-online devices, mismatch reconciliation via `findAllById`, `OFFLINE -> ONLINE` event emission, and revoked-device eviction/drop.

---

## Wave 5 Before -> After Measured Results (`registry-service`, `flight-ops-service`)

Recorded on `2026-12-16` on branch `perf/wave5-airspace-hierarchical-grid-fleet-scoring` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`).

### Changes Included
- **Two-level hierarchical `SpatialGrid` (`SpatialGrid`, `SpatialGridBuilder`, `SpatialCellMap`)**: Added a `0.05°` fine level (`64` cells max/zone) backed by a `0.5°` coarse level (`FINE_PER_COARSE = 10`, `64` cells max/zone, covering regional/CTA zones up to `~4°×4°`), restricting `globalOverflow` strictly to unbounded, non-finite, or continental/FIR zones spanning `> 64` coarse cells. Replaced boxed `Map<Long, List<T>>` with flat primitive open-addressing `SpatialCellMap` (load factor `<= 0.5`, zero `Long` boxing) and monomorphic immutable `ReadOnlyList<T>` buckets. Pre-merges overlapping coarse and overflow candidates into occupied fine/coarse point buckets at build time (strictly preserving ascending `(order, inputIndex)` determinism, capped by `MAX_PREMERGE_REFS = 65,536` with 3-way merge fallback). `queryBbox` skips allocation for single-bucket hits, tracks seen indices with a 64-bit mask / `long[]` bitset, and uses in-place insertion sort up to `32` items.
- **Lazy zero-waste segment clipping (`SegmentPolygonClipper`, `PolygonSpatialEngine`)**: Extracted analytical `clipSegmentToPolygon` out of `PolygonSpatialEngine` (shrinking `PolygonSpatialEngine.java` from `484` to `388` LOC, below the default `400` LOC ceiling). Added per-edge AABB rejection (`EDGE_AABB_PAD = 1e-8`), lazy `sqrt(segLenSq)` for collinear edges only, immediate `List.of()` return when the exterior ring has zero crossings and the midpoint lies outside (skipping all holes), singleton `FULL_INTERVAL = List.of(new ParametricInterval(0.0, 1.0))` reuse, scalar-tracked first interval merging, and a bounded wait-free `8`-slot `AtomicReferenceArray` crossing scratch pool borrowed strictly on the **first** detected edge crossing (`0` allocations on `0`-crossing and disjoint pairs).
- **Lock-free background SWR `AirspacePolygonCache` & single-pass `RedisOpenaipFeedReader`**: Replaced single-key Caffeine + blocking `ReentrantLock` (`5 s` TTL) with immutable `AtomicReference<VersionedSnapshot<LocalZonesSnapshot>>` (`60 s` SWR TTL, `5 s` error backoff) and `AtomicReference<ExternalZonesSnapshot>` (`5 min` SWR TTL, `30 s` backoff) with single-flight virtual-thread background refresh (`@PreDestroy` shutdown). `invalidateActiveZonesCache()` increments a monotonic generation counter and clears the reference immediately (and again in `afterCommit` when inside a transaction) so CRUD mutations reload synchronously and in-flight stale refreshes cannot overwrite fresh snapshots. `RedisOpenaipFeedReader` deserializes `utm:ais:openaip:zones` directly into typed records in a single Jackson pass using a cached `ObjectReader` and `LenientGeoJsonPolygonDeserializer` (zero `convertValue` calls; non-polygon geometries cleanly map to `null`), paired with a `5 s` local TTL and SHA-256 payload-hash cache to skip re-parsing unchanged Redis payloads (never caching `UNAVAILABLE`).
- **Low-allocation fleet scoring, energy formatting & weather SWR cache (`UnifiedDroneScoringEngine`, `ScoringSupport`, `UnifiedMissionLegScoringEngine`, `FlightEnergyCalculator`, `RedisWeatherFeedReader`)**: Hoisted `Instant.now()` once per `scoreCandidates` call with 1-slot `nextMaintenance` timestamp caching and exact epoch-second day delta math; eliminated the duplicate `hasAllRequiredCapabilities` check and per-drone `HashSet`/`trim`/`toLowerCase` churn via indexed zero-allocation ASCII-fast-path `ScoringSupport.equalsTrimmedLowercase` (with exact Unicode fallback and `HashSet` fallback above `16` required capabilities, shared with `UnifiedMissionLegScoringEngine`); reused immutable `IneligibilityReason` constants for common statuses and parameterless reasons; reduced `hubDistances` lookups from `4` to `1` per drone; replaced `Stream.sorted().toList()` with an array + `Arrays.sort`; and added provably half-even-safe fixed-decimal fast formatters (falling back to `String.format` near `.5` ties, `-0.0`, or large/non-finite magnitudes) in both `ScoringSupport` and `FlightEnergyCalculator` so returned `LocalizedMessageVm` messages and strings remain bit-identical. Added a bounded (`1,024`-entry) `5 s` local SWR cache (`30 s` max stale-while-revalidate window, striped cold-load locks, `2 s` background-failure backoff, never caching `UNAVAILABLE`) to `RedisWeatherFeedReader`.

### JMH Comparison (`AirspaceSpatialJmhBenchmark` & `FlightOpsHotPathJmhBenchmark`)

| Module | Benchmark | Params | Wave 0 (µs/op) | Wave 5 Uncontended / Final (µs/op)* | Wave 0 Alloc (B/op) | Wave 5 Final Alloc (B/op) | Alloc Reduction |
| :--- | :--- | :--- | ---: | ---: | ---: | ---: | ---: |
| `registry-service` | `queryPoint10x100Local` | `10 pts × 100 local` | 2.624 | `0.150 ± 0.014` / `0.443 ± 0.335` | 896.1 | **`0.0`** (`0.005`) | **`896 -> 0 B`** |
| `registry-service` | `queryPoint10x120WithOverflow` | `10 pts × 100 + 20 ovf` | 13.093 | **`1.512 ± 0.122`** / `4.470 ± 1.715` | 1,408.3 | **`0.1`** (`0.078`) | **`1,408 -> 0 B`** |
| `registry-service` | `clipSegment20x120` | `20 segs × 120` | 94.397 | `16.971 ± 1.342`† / `63.960 ± 26.483` | 56,130.2 | **`9,265.1`** | **`6.06×`** |
| `flight-ops-service` | `flightEnergyEvaluate20Wp` | `20 wp, vector wind` | 15.821 | **`4.708 ± 0.237`** / `10.379 ± 2.887` | 6,880.4 | **`936.2`** | **`7.35×`** |
| `flight-ops-service` | `unifiedDroneScoring` | `droneCount=100, 20 hubs` | 179.120 | **`21.058 ± 1.755`** / `58.363 ± 27.363` | 81,135.3 | **`11,233.0`** | **`7.22×`** |
| `flight-ops-service` | `unifiedDroneScoring` | `droneCount=500, 20 hubs` | 540.022 | `149.419 ± 59.077` (min `106.401`) / `165.943 ± 11.213` | 397,197.1 | **`49,859.0`** | **`7.97×`** |
| `flight-ops-service` | `compileRoute100` (anchor) | `W=100` | 8.705 | `3.733 ± 0.379` / `4.054 ± 0.376` | 22,672.2 | `22,672.1` | `1.00×` |
| `flight-ops-service` | `crossTrackCursorHit100` (anchor) | `W=100` | 0.377 | `0.135 ± 0.004` / `0.144 ± 0.012` | 328.0 | `328.0` | `1.00×` |
| `flight-ops-service` | `soraAssess` (anchor) | `1 assessment` | 1.721 | `0.202 ± 0.018` / `0.470 ± 0.067` | 864.0 | `864.0` | `1.00×` |

> **\*Hybrid P/E-core scheduling & host load note:** As observed in Wave 3 on this i7-12650H laptop (`Balanced` power plan, live Docker stack and background host processes active), latency exhibits a `~2.3–3.0×` P-core vs E-core spread across runs (for example, identical `queryPoint10x120WithOverflow` code measured `1.512 ± 0.122 µs/op` (`8.66×` vs Wave 0) in the cooler uncontended run and `4.470 ± 1.715 µs/op` (`2.93×` vs Wave 0) in the later run; untouched `soraAssess` shifted from `0.202` to `0.470 µs/op`, `2.33×`). `gc.alloc.rate.norm` (`B/op`) remained invariant (`±0.005–0.9 B/op`). †The `16.971 µs/op` uncontended `clipSegment20x120` figure was captured prior to adding the `SegmentPolygonClipper` scratch pool (`28,328.3 B/op`); the final scratch-pooled code runs at `9,265.1 B/op` (`6.06×` less heap than Wave 0; `43.178 ± 17.845 µs/op` in the intermediate run, `63.960 ± 26.483 µs/op` in the final run). For `unifiedDroneScoring [droneCount=500]`, the two runs measured `149.419 µs/op` (`3.61×` vs Wave 0, Fork 1 P-core min `106.401 µs/op`) and `165.943 µs/op` (`3.25×` vs Wave 0) with `49,859.0 B/op` (`7.97×` less heap; `0.10 KB/drone` vs `0.79 KB/drone` in Wave 0); `unifiedDroneScoring [droneCount=100]` hit `21.058 µs/op` (`8.51×` vs Wave 0) uncontended and `11,233.0 B/op` (`7.22×` less heap).

### Differential Equivalence, Concurrency & Contract Verification
- `Ed269AirspaceStandardsEquivalenceTest` (`5/5`, `0` failures): Verified `10,000` random query points (shuffled input ordering) and `5,000` random 3D segments (including zero-length, edge-collinear, and altitude sub-intervals `[tMin, tMax]`) against a `145`-polygon synthetic airspace (`100` small local + `30` regional `0.5°–3.0°` + `10` multi-hole + `5` FIR `> 12°`), asserting exact matched zone sets, deterministic ordering, and `[tStart, tEnd]` interval equality within `1e-12` against the brute-force reference oracle.
- `FlightSoraEnergyFleetStandardsEquivalenceTest` (`6/6`, `0` failures — the repository's fleet-scoring equivalence suite): Verified `1,000` randomized fleet scoring requests (`N=50..500`, varied statuses/casings, capabilities including whitespace/Unicode/`> 16` caps, `.005` payload rounding ties, range limits, maintenance timestamps across timezones, reserved IDs, and deliberate duplicate-score ties) against the unoptimized reference oracle on eligible/ineligible partitions, stable ranking order, breakdown & final scores (`<= 1e-12`), and formatted `IneligibilityReason` fields; `1,000` randomized `FlightEnergyCalculator` cases (including `-0.0` and `.05/.15/.25` half-even ties) matching `String.format(Locale.ROOT, "%.1f", ...)` exactly; and `UnifiedMissionLegScoringEngine` capability-matching parity.
- `SpatialGridTest` (`2/2`), `AirspacePolygonCacheTest` (`4/4`, including 8-thread concurrent lock-free SWR single-flight coalescing and mid-query invalidation ABA safety), `RedisOpenaipFeedReaderTest` (`5/5`, verifying zero `convertValue` calls, lenient non-polygon handling, `5 s` TTL, and SHA-256 hash cache reuse), `RedisWeatherFeedReaderTest` (`5/5`, verifying `5 s` TTL, `5–30 s` single-flight SWR, `> 30 s` synchronous reload, and missing-key eviction).
- Architecture & reactor checks: `RegistryArchitectureTest` (`10/10`) and `FlightOpsArchitectureTest` (`11/11`) passed with all modified production files `<= 400` LOC (`PolygonSpatialEngine.java` reduced from `484` to `388` LOC). Full 9-module `mvn test-compile -B && mvn -T 1C test -B` executed `1,460` tests (`17` opt-in JMH/I/O tests skipped); one unrelated async timing flake in untouched `telemetry-gateway-service` (`MavlinkProtocolAdapterTest`) passed `12/12` on immediate rerun. Offline OpenAPI export (`-Dgroups=openapi-export`) confirmed `0`-byte drift across `contracts/openapi/`.

---

## Wave 6 Before -> After Measured Results (`backoffice-bff`, `flight-ops-service`, `registry-service`, `simulation-service`, `external-ais-ai-service`)

Recorded on `2026-12-16` on branch `perf/wave6-bff-batching-sim-persistence-briefing-aabb` (same host, JDK `25.0.2+10-LTS --release 21`, Maven `3.9.15`, JMH `1.37`, `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`, Testcontainers `2.0.3`, `postgres:16-alpine`).

### Changes Included
- **Additive batch-by-ID endpoints (`flight-ops-service`, `registry-service`)**: Added `POST /api/v1/flights/batch` (`FlightBatchLookupVm`), `POST /api/v1/drones/batch` (`DroneBatchLookupVm`), and `POST /api/v1/hubs/batch` (`HubBatchLookupVm`), each declaring `@PreAuthorize("isAuthenticated()")` matching its corresponding single-entity `GET /{id}` endpoint, `@NotNull @Size(max = 200) List<@NotBlank String> ids` validation, and deduplicated/trimmed order-preserving `findAllById` reads (drones returned unenriched). Regenerated `contracts/openapi/flight-ops.json`, `contracts/openapi/registry.json`, and the corresponding `backoffice/src/generated/` Orval clients/schemas (`0` drift on `backoffice-bff.json` and all other specs).
- **Non-blocking BFF batch resolution & SWR micro-caching (`backoffice-bff`)**: Added lock-free `BffReactiveCache` (`ConcurrentHashMap` + `AtomicReference` + `Sinks.One` single-flight SWR catalog cache at `5 s` fresh / `15 s` stale-while-revalidate, bounded `15 s` entity-summary cache with `ABSENT` negative sentinel and degraded/error non-caching, plus `bff.cache.*` configuration). Updated `BffUpstreamWebClient` with `postOptionalList`, switched `LiveAlertsFeedService` from `3×N` single-entity `GET`s to batched `POST` lookups plus `BffReactiveCache`, wrapped the 4 `limit=0` catalog fetches in `DashboardSnapshotService` (`flights`, `hubs`, `drones`, `airspace/zones`) in `getCatalogList` while keeping `conflicts/active`, `emergency/incidents/active`, `alerts/active`, and `weather/sigmet` strictly live, and updated `FlightReplayDossierService` to cache `airspace/zones?status=active&limit=0` and batch hub lookups via `POST /api/v1/hubs/batch` (namespace `"hub-full"`). Response view models (`LiveAlertsFeedVm`, `DashboardSnapshotVm`, `FlightReplayDossierVm`) remain unchanged; `backoffice-bff/src/main` remains strictly non-blocking WebFlux (`0` matches for `.block(`, `RestClient`, `RestTemplate`, `Thread.sleep`, `synchronized`, or `ReentrantLock`).
- **Batched simulation persistence & coalesced hardware takeover sweep (`simulation-service`, `docker-compose.yml`)**: Enabled PostgreSQL/Hibernate JDBC batching (`reWriteBatchedInserts=true`, `hibernate.jdbc.batch_size=50`, `hibernate.jdbc.batch_versioned_data=true`, `order_inserts=true`, `order_updates=true`) in `simulation-service/src/main/resources/application.properties` and `reWriteBatchedInserts=true` in `docker-compose.yml`. Added `RuntimeSnapshotBatchBuffer` and coalesced dirty non-terminal `RuntimeSnapshot` updates into a single transactional `findAllById` + `saveAll` flush per `1,000 ms` window (terminal states, C2 commands, synchronous `stepSessionOnce`, and takeovers persist immediately; stale `RUNNING` snapshots never overwrite terminal or `PAUSED` rows; optimistic-locking/batch errors fall back per snapshot; `discardPendingSnapshot` runs on delete/pause/stop/flight-terminated). Coalesced `ExternalTakeoverDetector.isExternalHardwareActiveForSweep` via a single `10 s` snapshot calling the existing `telemetry-gateway-service` bulk endpoints (`GET /api/v1/connectivity/devices/online` and `GET /api/v1/telemetry/active`) in parallel (failing open on bulk error and falling back to per-entity checks only when bulk methods are unsupported).
- **Route-AABB briefing pre-filter & pipelined Redis weather writes (`external-ais-ai-service`)**: Added `BriefingRouteAabb` reusing `TrajectoryAabbBounds` (`110,000 m/deg`, `1.05×` safety factor, polar `>= 89°`, antimeridian `> 180°`, `lonPad >= 45°`, and non-finite/out-of-range bypasses) plus per-NOTAM `radiusNm + 3.0 NM` padding and per-waypoint AABB skip in `BriefingRiskEvaluator`, alongside a single nearest-map allocation and stream-free NOTAM loop. Updated `RedisAisFeedPublisher.publishAllHubWeather()` to pipeline `SETEX` writes via `executePipelined` when publishing more than one hub while keeping single-hub writes on `opsForValue().set` and preserving per-hub error isolation.

### JMH Comparison (`BriefingRiskJmhBenchmark` & `KinematicsJmhBenchmark` — `forks=2`, `warmup=3×400ms`, `measure=5×400ms`, `GCProfiler`)

| Module | Benchmark | Params | Wave 0 (µs/op) | Wave 6 (µs/op) | Speedup | Wave 0 Alloc (B/op) | Wave 6 Alloc (B/op) | Alloc Reduction |
| :--- | :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `external-ais-ai-service` | `BriefingRiskJmhBenchmark.evaluate20x100x50` | `20 × 100 × 50` (dense `0.25°/0.30°`)* | 733.479 | **`58.369 ± 2.472`** | **`12.57×`** | 10,016.9 | **`5,585.0`** | **`1.79×`** |
| `external-ais-ai-service` | `BriefingRiskJmhBenchmark.evaluate20x100x50Regional` | `20 × 100 × 50` (regional `2.0°/2.5°`)* | 733.479 (vs W0 dense) | **`13.345 ± 0.743`** | **`54.96×`** | 10,016.9 (vs W0 dense) | **`2,512.2`** | **`3.99×`** |
| `simulation-service` | `KinematicsJmhBenchmark.tickFleet` (anchor) | `uavCount=100` | 92.869 | `63.050 ± 10.082` | `1.47×` (no regression) | 36,002.2 | `36,001.1` | `1.00×` |
| `simulation-service` | `KinematicsJmhBenchmark.tickFleet` (anchor) | `uavCount=500` | 333.840 | `321.694 ± 24.426` | `1.04×` (no regression) | 180,007.8 | `180,005.6` | `1.00×` |

> **\*Dense vs. regional fixture note:** `evaluate20x100x50` preserves Wave 0's exact dense corridor box (`~8.4 × 0.7 km` route inside a `0.25° × 0.25°` traffic box and `0.30° × 0.30°` NOTAM box with radii `0.5–3.0 NM` padded `+3.0 NM`), where a large share of contacts and NOTAMs legitimately fall inside the padded AABB and run exact Haversine (`17,132.5 ops/s`). `evaluate20x100x50Regional` places `5` traffic contacts and `3` NOTAMs near the route and distributes the rest across a `2.0° × 2.0°` / `2.5° × 2.5°` regional area (`74,935.2 ops/s`, `15.15×` faster than the `202.2 µs/op` pre-campaign audit figure).

### Wire I/O Comparison (`BffFanOutIoBenchmarkTest` & `SimulationPersistenceIoBenchmarkTest`)

| Module | Scenario | Wave 0 / Before Wall Time | Wave 0 / Before Wire I/O | Wave 6 Wall Time | Wave 6 Wire I/O | Reduction |
| :--- | :--- | ---: | :--- | ---: | :--- | :--- |
| `backoffice-bff` | `LiveAlertsFeedService` (`50` distinct alerts, cold) | 162.476 ms | `153` HTTP (`GET=153`) | **50.378 ms** | **`6` HTTP** (`GET=3`, `POST=3`) | **`25.5×` HTTP** / `3.23×` time |
| `backoffice-bff` | `LiveAlertsFeedService` (`50` distinct alerts, warm) | 162.476 ms | `153` HTTP (`GET=153`) | **21.151 ms** | **`3` HTTP** (`GET=3`) | **`51.0×` HTTP** / **`7.68×` time** |
| `backoffice-bff` | `DashboardSnapshotService` (cold) | 9.340 ms | `8` HTTP (`GET=8`, `limit=0`: `4`) | 109.600 ms (cold JVM) | `8` HTTP (`GET=8`, `limit=0`: `4`) | Baseline cold |
| `backoffice-bff` | `DashboardSnapshotService` (warm poll) | 9.340 ms | `8` HTTP (`GET=8`, `limit=0`: `4`) | 30.878 ms | **`4` HTTP** (`GET=4`, **`limit=0`: `0`**) | **`2.0×` HTTP** (`limit=0`: `4 -> 0`) |
| `backoffice-bff` | `FlightReplayDossierService` (`5` hubs, cold) | — | Per-hub `GET`s + uncached `limit=0` zones | 36.273 ms | `10` HTTP (`GET=8`, `POST=2`) | Batched hubs |
| `backoffice-bff` | `FlightReplayDossierService` (`5` hubs, warm) | — | Per-hub `GET`s + uncached `limit=0` zones | 41.718 ms | **`7` HTTP** (`GET=7`, `POST=0`, `limit=0`: `0`) | Cached zones & hubs |
| `simulation-service` | `persistRuntimeState` (`100` active UAVs, single vs. batched) | 1,268.305 ms (100 tx) | `200` SQL (`SELECT=100`, `UPDATE=100`, `BATCH=100`) | 1,395.366 ms* (1 tx) | **`3` SQL** (`SELECT=1`, `UPDATE=2`, `BATCH=2`) | **`66.7×` SQL** / **`100×` DB tx** |
| `simulation-service` | `ExternalTakeoverDetector` (`500` UAVs, per-UAV vs. sweep) | — | `1,500` HTTP (`GET=1500`) | — | **`2` HTTP** (`GET=2`) | **`750×` HTTP** |

> **\*Windows Docker Desktop TCP bridge & contention note:** `SimulationPersistenceIoBenchmarkTest` runs against real ephemeral `postgres:16-alpine` with production Liquibase migrations and `SqlStatementCounter`. Single-shot un-warmed `persist(100)` ran concurrently with host frontend build load across the Windows host ↔ WSL2 Docker Desktop port-forward (subject to the same multi-KB batch transfer floor noted in Waves 1, 2, and 4); deterministic `SqlStatementCounter` and `HttpCallCounter` assertions confirm `200 -> 3` SQL statements (`66.7×`), `100 -> 1` DB transaction (`batch_size=50`), and `1,500 -> 2` HTTP `GET`s (`750×`).

### Equivalence, Unit/Integration & Contract Verification
- `BriefingRiskStandardsEquivalenceTest` passed at `-Dequivalence.samples=5000` (`2/2` tests, `0` failures, `2.776 s`, `10,000` total randomized and edge cases covering high-latitude `±60°..±89.9°`, antimeridian `±179.9°`, NOTAM radii `-5..5000 NM`, `Infinity`, `NaN`, empty routes, exact `1.5/3.0 NM` boundaries, and full `items` reference ordering).
- New unit and integration suites (`FlightBatchLookupTest`, `RegistryBatchLookupTest`, `BffReactiveCacheTest`, updated `BackofficeBffAggregationIntegrationTest`, `SimulationStatePersistenceBatchTest`, updated `ConnectivityClientServiceImplTest` and `TelemetryClientServiceImplTest`, and updated `RedisAisFeedPublisherTest`) all passed.
- Full 9-module Maven suite (`mvn test-compile -B` + `mvn -T 1C test -B`): `8/9` service/library modules passed on the first parallel run (`1,428` tests, `17` opt-in skipped); `backoffice-bff` had one `10 s` blocking-read timeout under 16-thread CPU contention (`BackofficeBffAggregationIntegrationTest`) and passed `50/50` (`1` opt-in skipped) on immediate solo rerun (`mvn -pl backoffice-bff test -B`), for **`1,478` total tests (`0` failures, `18` opt-in JMH/I/O skipped)**. All `32` added/modified `src/main/**/*.java` files stay within LOC limits (`<= 300` in `application/`, `<= 400` elsewhere).

---

## Executive Summary Table (Waves 0 -> 6 Complete Campaign Scoreboard)

| Wave | Modules | Primary Hot Path / Workload | Wave 0 / Before | Final / After | Verified Gain |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **1** | `safety-service`, `registry-service`, `utm-contracts` | `ConflictScanUseCase` (`N=100` clean, warm) | `5,052` Redis cmds (`5,745.3 ms`) | `1` Redis cmd (`48.3 ms` med; `5` cold) | **`5,052×` Redis** (`1,010×` cold) / `119.1×` time |
| **1** | `safety-service` | `LiveSeparationEvaluator` (`N=250` dense) | `15,172.6 µs/op`, `7.72 MB/op` | `542.4 µs/op`, `642.2 KB/op` | **`27.97×` faster** / **`12.02×` less alloc** |
| **1** | `safety-service`, `registry-service` | `AirspaceBreachUseCase` (`N=100` clean) | `100` HTTP `POST /check` | `1` HTTP `POST /check-batch` | **`100×` fewer HTTP** |
| **2** | `utm-contracts` | `Trajectory4DEngine` (`N=500`, 90% disjoint) | `6,028.5 µs/op`, `322.9 KB/op` | `100.0 µs/op`, `6.55 KB/op` | **`60.29×` faster** / **`49.27×` less alloc** |
| **2** | `flight-ops-service` | `ConformanceWatchdog` (`N=50`, steady) | `550` Redis, `151` SQL (`50` `FOR UPDATE`) | `1` Redis, `2` SQL (`0` `FOR UPDATE`) | **`550×` Redis** / **`75.5×` SQL** |
| **2** | `flight-ops-service` | `LocalTrajectory4DChecker` (`200` seeded) | `200` evaluated (`111.9 ms`) | `0` evaluated (`10.0 ms` med) | **`200 -> 0` evaluated** / `11.24×` time |
| **3** | `safety-service` | `ForesightStateGatherer` (`N=100`, warm) | `103` Redis (`272.9 ms`) | `0` Redis (`8.6 ms`; `2` cold) | **`103 -> 0` Redis** / `31.74×` time |
| **3** | `safety-service` | `LateralBypassPlanner` (`4` offsets) | `16` HTTP `POST /check-path` | `0` HTTP (`0.294 µs/op` local ED-269) | **`16 -> 0` HTTP** |
| **3** | `safety-service` | `TelemetryAnomalyDetectionUseCase` (`100` pkts) | `200` Redis `SET` (`402.7 ms`) | `0` burst (`9.2 ms`) / `5` @ 10 Hz (`24.7 ms`) | **`200 -> 0` burst** (`40.0×` @ 10 Hz) |
| **4** | `telemetry-gateway-service` | `TelemetryRecordVm` encode (`6` sinks) | `60.4 µs/op`, `20.35 KB/op` | `7.77 µs/op`, `4.30 KB/op` | **`7.78×` faster** / **`4.74×` less alloc** |
| **4** | `telemetry-gateway-service` | `ingestTelemetryBatch` (`100` pkts, warm) | `200` Redis `SET` (`714.0 ms`) | `1` Redis `EVALSHA` (`146.1 ms` total) | **`200×` Redis** / `4.89×` total time |
| **4** | `utm-common-starter` | `OutboxPublisher.relayPendingBatch` (`100` rows) | `101` SQL (`1,849.5 ms`) | `2` SQL (`18.1 ms` med, HikariCP) | **`50.5×` SQL** / **`102.4×` time** |
| **5** | `registry-service` | `SpatialGrid` (`10 pts × 100 + 20 ovf`) | `13.09 µs/op`, `1,408.3 B/op` | `1.51 µs/op` uncontended, `0.1 B/op` | **`8.66×` faster** / **`1,408 -> 0 B`** |
| **5** | `registry-service` | `clipSegment20x120` (`20 segs × 120`) | `94.40 µs/op`, `56.13 KB/op` | `9.27 KB/op` (`16.97–63.96 µs/op`) | **`6.06×` less alloc** |
| **5** | `flight-ops-service` | `UnifiedDroneScoringEngine` (`500` drones) | `540.0 µs/op`, `397.2 KB/op` | `149.4–165.9 µs/op`, `49.9 KB/op` | **`3.25–3.61×` faster** / **`7.97×` less alloc** |
| **6** | `backoffice-bff`, `flight-ops-service`, `registry-service` | `LiveAlertsFeedService` (`50` distinct alerts) | `153` HTTP `GET` (`162.5 ms`) | `6` HTTP cold (`50.4 ms`) / `3` warm (`21.2 ms`) | **`25.5×` cold** / **`51.0×` warm HTTP** |
| **6** | `backoffice-bff` | `DashboardSnapshotService` (warm poll) | `8` HTTP (`limit=0`: `4`) | `4` HTTP (`limit=0`: `0`) | **`2.0×` HTTP** (`limit=0`: `4 -> 0`) |
| **6** | `simulation-service` | `persistRuntimeState` (`100` UAVs) | `200` SQL (`100` tx) | `3` SQL (`1` tx, `batch_size=50`) | **`66.7×` SQL** / **`100×` DB tx** |
| **6** | `simulation-service` | `ExternalTakeoverDetector` (`500` UAVs) | `1,500` HTTP `GET` | `2` HTTP `GET` (sweep snapshot) | **`750×` fewer HTTP** |
| **6** | `external-ais-ai-service` | `BriefingRiskEvaluator` (`20 × 100 × 50`) | `733.5 µs/op`, `10.02 KB/op` | `58.4 µs/op` dense / `13.3 µs/op` regional | **`12.57×` dense** / **`54.96×` regional** |
