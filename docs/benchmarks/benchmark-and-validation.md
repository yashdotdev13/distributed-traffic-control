# Benchmark and Validation

> **Historical validation note:** The gateway-based deployment, k6 runs, and AWS load-balancer experiments documented here were performed against the earlier application architecture. They are historical measurements, not performance or availability guarantees for the v2.0.0 library. Use the current v2 module tests and consumer integration example to validate the library.

This document describes the performance benchmarks and validation activities performed for Distributed Traffic Control.

It covers single-gateway and multi-gateway performance, quota behavior, automated testing, and gateway failure experiments.

Benchmark results are specific to the environment and workload used during testing. They should not be interpreted as universal performance guarantees.

## 1. Validation overview

The project has been validated through several complementary approaches:

- Automated Maven test suite.
- Redis-backed integration testing.
- Docker image build and container health checks.
- k6 load testing.
- Multi-gateway deployment testing.
- AWS Application Load Balancer gateway failure experiment.

Each validation approach covers a different aspect of system behavior. Passing automated tests does not, by itself, establish production readiness.

## 2. Automated test results

The complete test suite was executed on December 13, 2026.

| Result | Count |
|---|---:|
| Tests | 229 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

**Build result:** `BUILD SUCCESS`

These results represent the test execution performed on that date. They should not be interpreted as a guarantee that future revisions will produce the same results.

### Run the test suite

From the repository root:

```powershell
.\mvnw.cmd verify
```

On environments where the Maven wrapper is invoked through a shell script:

```bash
./mvnw verify
```

The repository CI workflow also runs Maven verification.

### Redis lease integration tests

The Redis lease integration tests validate the behavior of distributed lease coordination against Redis.

The recorded `RedisLeaseCoordinatorIntegrationTest` execution completed with:

| Result | Count |
|---|---:|
| Tests | 33 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

The tested scenarios included:

- Concurrent capacity allocation.
- Capacity removal.
- Lease consumption.
- Wrong-owner validation.
- Lease renewal.
- Wrong-owner renewal validation.
- Lease release.
- Expired lease reclamation.

These tests provide focused validation of lease ownership, capacity constraints, and lifecycle operations.

## 3. Load testing methodology

The project uses k6 to evaluate request-processing behavior under concurrent load.

Two deployment scenarios were measured:

1. **Single gateway:** Requests are sent to one gateway instance.
2. **Three gateways:** Requests are distributed across three gateway instances using client-side round-robin selection in the k6 `distributed.js` script.

The distributed benchmark selects a gateway URL for each request using the virtual user and iteration number. It does not route requests through an AWS Application Load Balancer.

Both recorded runs used:

- 10 virtual users.
- 30 seconds of test duration.

The objective was to compare observed throughput and latency across the two deployment configurations.

The AWS Application Load Balancer failure and recovery experiment is documented separately.


## 4. Benchmark results

### Single-gateway scenario

<text>**Configuration:** One gateway instance, 10 virtual users, 30 seconds.</text>

| Metric | Result |
|---|---:|
| Total requests | 372,864 |
| Throughput | 12,399 req/s |
| Average latency | 0.737 ms |
| Median latency | 0.596 ms |
| p90 latency | 1.02 ms |
| p95 latency | 1.41 ms |
| Maximum latency | 73.85 ms |
| HTTP failures | 0 |

The single-gateway run recorded higher throughput and lower latency than the measured three-gateway run.

### Three-gateway scenario

<text>**Configuration:** Three gateway instances, 10 virtual users, 30 seconds.</text>

| Metric | Result |
|---|---:|
| Total requests | 128,487 |
| Throughput | 4,273 req/s |
| Average latency | 2.20 ms |
| Median latency | 1.63 ms |
| p90 latency | 3.66 ms |
| p95 latency | 5.10 ms |
| Maximum latency | 257.87 ms |
| HTTP failures | 0 |

The multi-gateway run demonstrated request processing across a distributed gateway deployment. However, it did not demonstrate a throughput improvement over the single-gateway run.

### Side-by-side comparison

| Metric | Single gateway | Three gateways |
|---|---:|---:|
| Requests | 372,864 | 128,487 |
| Throughput | 12,399 req/s | 4,273 req/s |
| Average latency | 0.737 ms | 2.20 ms |
| Median latency | 0.596 ms | 1.63 ms |
| p90 latency | 1.02 ms | 3.66 ms |
| p95 latency | 1.41 ms | 5.10 ms |
| Maximum latency | 73.85 ms | 257.87 ms |
| HTTP failures | 0 | 0 |

These measurements show that the tested multi-gateway configuration introduced additional overhead under the recorded workload.

They do not establish that adding gateway instances inherently reduces performance. The result depends on the deployment environme### Benchmark result artifacts

The k6 benchmark scripts use a shared summary utility:

```text
load-tests/lib/summary.js
```

Each completed run generates a JSON summary containing:

- Benchmark scenario and execution parameters.
- Request throughput.
- p50, p90, p95, and p99 latency.
- HTTP failure rate.
- Check pass rate.
- Threshold results.
- Raw metric summaries.

The generated report follows this naming convention:

```text
k6-summary-<scenario>-<timestamp>.json
```

The file is written to the k6 working directory.

Example commands:

```powershell
k6 run load-tests/baseline.js
```

Compare benchmark reports only when the scenario, workload parameters, environment, and starting conditions are equivalent.

For meaningful comparisons, use the same Redis starting state and inspect p99 latency alongside average and percentile latency.nt, load-balancing behavior, Redis performance, network overhead, and workload characteristics.



## 5. Understanding the results

A distributed deployment introduces coordination and communication overhead.

In this project, gateway instances share Redis-backed coordination for distributed capacity and quota-related operations.

The multi-gateway request path can therefore involve additional work compared with a single-gateway deployment.

Potential factors to investigate during further benchmarking include:

- Redis command latency.
- Network latency between gateways and Redis.
- Load-balancer routing behavior.
- Gateway CPU and memory utilization.
- Connection pooling and concurrency.
- Request distribution across gateway instances.
- Policy and quota evaluation paths.

These are investigation areas, not confirmed explanations for the measured throughput difference.

### Request distribution

The three-gateway benchmark showed uneven request distribution, with Gateway 1 receiving more requests than the other gateway instances.

This means the experiment did not establish balanced request distribution.

A production evaluation should inspect per-instance request counts and load-balancer behavior rather than assuming that all gateway instances receive an equal share of traffic.

## 6. Global capacity validation

The project also validates shared capacity behavior through distributed leases.

In the tested scenario:

- 10 leases were allocated.
- Each lease had a capacity of 10.
- The total allocated capacity was 100.

Once the shared capacity was exhausted, additional allocation could not obtain capacity from the global pool.

This demonstrates the intended capacity constraint across allocated leases.

It does not imply that every traffic request consumes a new lease. Gateways can reuse their locally available lease capacity.

## 7. Gateway failure experiment

The project performed an AWS gateway failure experiment using three gateway instances behind an Application Load Balancer.

### Experiment sequence

1. Three gateway instances were deployed.
2. The load balancer initially reported the gateway targets as healthy.
3. Gateway 2 was stopped.
4. The load balancer detected that Gateway 2 was unhealthy.
5. Ten successive requests were served by Gateway 1 and Gateway 3.
6. Gateway 2 was restarted.
7. All three gateway targets returned to a healthy state.

### Observed outcome

The experiment demonstrated gateway-level failure handling in the tested AWS environment.

The load balancer continued routing requests to the remaining healthy gateway instances while Gateway 2 was unavailable.

After Gateway 2 restarted, it returned to a healthy state.

**Scope of this validation:** This experiment tested gateway failure and recovery. It did not validate Redis failover, Redis outage recovery, or high availability of the Redis deployment.

## 8. HTTP responses versus traffic decisions

Traffic Control decisions and HTTP request failures are different concepts.

The evaluation API can return:

- `ALLOWED` — the request is permitted by the traffic-control decision.
- `REJECTED` — the request is denied by the traffic-control decision.

A `REJECTED` decision can still be returned through a successful HTTP response.

For example, an HTTP `200 OK` response containing a `REJECTED` decision is a valid evaluation result, not an HTTP transport failure.

When analyzing k6 results, distinguish between:

- HTTP-level failures.
- Traffic-control rejections.
- Quota exhaustion.
- Application exceptions.

This distinction is important when interpreting benchmark results.

## 9. CI validation

The repository includes a GitHub Actions CI workflow.

The workflow performs the following activities:

1. Checks out the repository.
2. Sets up Java 21 using Temurin.
3. Starts a Redis service for verification.
4. Runs Maven verification.
5. Builds the Docker image.
6. Starts Redis and the application container on an isolated Docker network.
7. Polls the application health endpoint.

The health check uses:

```text
/actuator/health
```

This provides automated validation of the build and basic container startup behavior.

It does not replace multi-instance load testing or production failure testing.

## 10. Limitations and future validation

The existing results provide useful evidence, but several areas require additional testing before making production performance or availability claims.

### Performance

- [ ] Repeat benchmarks with consistent environments and starting conditions.
- [ ] Test different virtual-user counts.
- [ ] Run longer-duration tests.
- [ ] Measure CPU and memory utilization.
- [ ] Measure Redis latency and resource utilization.
- [ ] Investigate uneven gateway request distribution.
- [ ] Evaluate throughput under different policy configurations.
- [ ] Test behavior under sustained quota exhaustion.

### Reliability

- [ ] Test Redis unavailability.
- [ ] Test Redis recovery after an outage.
- [ ] Validate Redis failover behavior in a highly available deployment.
- [ ] Test gateway termination while holding unused lease capacity.
- [ ] Validate lease expiration and reclamation under failure conditions.
- [ ] Test graceful shutdown during active traffic.

### Scalability

- [ ] Evaluate additional gateway instances.
- [ ] Measure Redis connection and command load as gateway count increases.
- [ ] Evaluate the impact of global capacity and lease configuration.
- [ ] Verify request distribution under different load-balancer configurations.

These are future validation activities, not completed experiments.

## 11. v1.2.0 release validation

The following checks summarize the validation completed for the v1.2.0 release preparation.

### Completed

- [x] Full Maven verification: 229 tests passed.
- [x] Redis lease integration tests: 33 tests passed.
- [x] Zero test failures, errors, or skipped tests.
- [x] Single-gateway and three-gateway benchmark documentation reviewed.
- [x] Distributed benchmark configuration aligned to 10 virtual users and 30 seconds.
- [x] MkDocs documentation built successfully with strict mode.
- [x] Historical benchmark results retained without modification.
- [x] Gateway failure and recovery experiment documented separately.

### Remaining

- [ ] Execute fresh k6 benchmarks using the updated scripts.
- [ ] Review the final v1.2.0 release documentation.

## 12. Conclusion

The current validation demonstrates:

- The complete automated test suite passed with 229 tests and no failures, errors, or skips in the December 13, 2026 run.
- The application completed the recorded single-gateway and three-gateway k6 benchmarks without HTTP failures.
- Distributed lease allocation enforced the tested global capacity constraint.
- The AWS gateway failure experiment demonstrated continued request handling by the remaining healthy gateway instances.
- The CI workflow verifies the Maven build and basic container health.

The benchmark results also highlight areas that need further investigation, particularly multi-gateway throughput and uneven request distribution.

Distributed Traffic Control is an actively developed project. Further performance, reliability, and production-environment testing will strengthen its operational readiness.

## 12. Related documentation

- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Deployment](../guides/deployment.md)
- [Monitoring](../guides/monitoring.md)
- [Redis Operations](../operations/redis-operations.md)
- [Production Readiness Checklist](../operations/production-checklist.md)