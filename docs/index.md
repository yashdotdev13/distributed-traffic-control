# Distributed Traffic Control

**A distributed traffic-control system built with Java, Spring Boot, and Redis.**

Distributed Traffic Control is an open-source project exploring how multiple application instances can enforce shared traffic quotas through distributed coordination.

It uses Redis-backed lease allocation to distribute quota capacity across gateway instances while maintaining a shared global limit.

The project focuses on the engineering challenges behind distributed rate limiting: concurrency, atomic operations, lease ownership, capacity reclamation, failure handling, observability, and graceful shutdown.

---

## Why this project?

In a distributed application, running multiple gateway instances introduces a coordination problem.

If every instance independently maintains its own rate-limit counter, the combined traffic can exceed the intended global quota.

For example, consider a system with a global quota of 1,000 requests:

- Gateway 1 independently allows 1,000 requests.
- Gateway 2 independently allows 1,000 requests.
- Gateway 3 independently allows 1,000 requests.

The effective system-wide allowance could reach 3,000 requests instead of the intended 1,000.

Distributed Traffic Control explores a different approach: allocate portions of a shared quota to individual gateway instances through Redis-backed leases.

This allows gateways to make local traffic decisions while coordinating access to a shared global capacity.

## Key capabilities

- **Distributed quota coordination** — multiple gateway instances share a common quota.
- **Redis-backed leases** — gateway instances acquire, consume, renew, and release allocated capacity.
- **Atomic operations** — Redis Lua scripts protect critical lease lifecycle operations.
- **Lease expiration and reclamation** — unused capacity can be recovered after lease expiration.
- **Failure handling** — coordination behavior is designed around gateway failures and lease ownership.
- **Observability** — application metrics, Prometheus, Grafana, and OpenTelemetry tracing.
- **Graceful shutdown** — gateways handle lease cleanup during application termination.
- **Integration testing** — concurrency and lease behavior are validated using automated tests and Testcontainers.

## Technology stack

| Area | Technologies |
|---|---|
| Language | Java 21 |
| Application framework | Spring Boot |
| Distributed coordination | Redis |
| Persistence and Redis integration | Spring Data Redis |
| Metrics | Micrometer, Prometheus |
| Dashboards | Grafana |
| Distributed tracing | OpenTelemetry, Jaeger |
| Testing | JUnit, Spring Boot Test, Testcontainers |
| Containerization | Docker, Docker Compose |
| Load testing | k6 |
| Build | Maven |

## Architecture at a glance

```text
                 Incoming Requests
                         |
                         v
                Load Balancer
                         |
             +-----------+-----------+
             |           |           |
             v           v           v
         Gateway 1   Gateway 2   Gateway 3
             |           |           |
             +-----------+-----------+
                         |
                         v
                   Redis Cluster
                 Shared Quota State
                         |
             Distributed Lease Management
```

Each gateway instance operates with allocated quota capacity. Redis coordinates the shared capacity and maintains the state required for lease management.

See [Architecture Overview](architecture/overview.md) for the detailed design.

## Documentation

| Section | Description |
|---|---|
| Getting Started | Installation, quick start, and configuration |
| Architecture | Components, distributed coordination, lease lifecycle, and failure handling |
| Guides | Local development, deployment, monitoring, and troubleshooting |
| Operations | Redis operations, graceful shutdown, and production readiness |
| Benchmarks | Performance measurements and validation methodology |
| Reference | API and configuration reference |
| Contributing | Development workflow and contribution guidelines |

## Integration Examples

The repository includes two Spring Boot integration examples:

| Example | Description |
|---|---|
| [Spring Boot REST Client](https://github.com/yashdotdev13/distributed-traffic-control/blob/main/examples/spring-boot-client/README.md) | Integrates with the traffic-control service through HTTP REST APIs. |
| [Spring Boot Auto-Configuration Consumer](https://github.com/yashdotdev13/distributed-traffic-control/blob/main/examples/spring-boot-autoconfiguration-consumer/README.md) | Integrates directly with the library using Spring Boot auto-configuration and dependency injection. |

Both examples demonstrate different integration approaches for applications using Distributed Traffic Control.

## Project status

This is an actively developed engineering project. Its documentation distinguishes implemented functionality, tested behavior, historical benchmark results, and production-hardening considerations.

Performance measurements are environment-specific and should not be interpreted as universal throughput guarantees.

## Contributing

Contributions, bug reports, technical discussions, and suggestions are welcome.

Start with the [Contributing Guide](contributing.md) and review the project's contribution guidelines before submitting a pull request.

## License

Distributed Traffic Control is licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).