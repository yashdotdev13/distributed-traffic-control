# Monitoring and Observability

This guide covers monitoring a Spring Boot application that integrates Distributed Traffic Control v2.

Distributed Traffic Control is a library embedded in the consumer application's process. It does not deploy or manage a monitoring stack, expose a standalone gateway, or require a particular metrics or tracing backend. The consumer application owns its Actuator endpoints, telemetry exporters, backend services, dashboards, retention, and alerting.

The relevant library modules include Micrometer Observation integration. The exact signals available depend on the selected implementation and the code paths exercised by the application. Verify the meters and observations in the running application before building dashboards or alerts around specific names.

## 1. Observability model

A typical consumer application can connect its instrumentation to the monitoring systems already used by its team.

```mermaid
flowchart TB
    App[Consumer Spring Boot Application]
    DTC[Distributed Traffic Control v2]
    Micrometer[Micrometer Metrics and Observation]
    MetricsBackend[Metrics Backend]
    TraceExporter[Tracing Exporter]
    TraceBackend[Tracing Backend]
    App --> DTC
    DTC --> Micrometer
    App --> Micrometer
    Micrometer --> MetricsBackend
    Micrometer --> TraceExporter
    TraceExporter --> TraceBackend
```

| Concern | Responsibility |
|---|---|
| Consumer application | Configures and operates health, metrics, and tracing endpoints |
| Distributed Traffic Control | Provides traffic-control functionality and instrumentation where implemented |
| Micrometer | Supplies the instrumentation and observation APIs used by the application and library |
| Metrics backend | Collects and stores metrics using the application's configured exporter or scrape endpoint |
| Tracing backend | Receives and displays traces through the application's configured tracing exporter |

Metrics and traces are different signals. A metrics backend typically helps identify trends and aggregate behavior; traces help investigate the execution path and timing of individual operations.

## 2. Application health

Health endpoints belong to the consumer Spring Boot application's Actuator configuration. The library does not define a universal application health URL or require a specific readiness configuration.

If the consumer application uses Spring Boot Actuator, configure and expose only the endpoints needed by the deployment platform.

For example, an application may expose health and information endpoints:

```properties
management.endpoints.web.exposure.include=health,info
management.endpoint.health.probes.enabled=true
```

If Redis-backed coordination is enabled, decide how Redis availability should affect the application's readiness. The correct policy depends on whether the application can safely serve requests when Redis is unavailable and on the consumer application's own failure-handling design.

Do not assume that the library's Redis failure-strategy property automatically changes readiness or provides automatic fail-open/fail-closed behavior. In the current v2 runtime, `FAIL_OPEN` and `FAIL_CLOSED` are declared configuration values but are not wired to automatic fallback behavior.

## 3. Metrics

The library includes Micrometer integration in relevant modules. The consumer application should use its existing metrics configuration and verify the actual meters exposed by the selected starter and execution paths.

Useful operational areas to investigate include:

- Traffic decision activity and outcomes.
- Decision processing latency.
- Lease allocation and coordination activity when using Redis-backed coordination.
- Quota exhaustion and capacity pressure.
- Application errors and dependency failures.

These are monitoring areas, not a promise that every application exposes a particular metric name or tag set. Inspect the running application's metrics endpoint or meter registry to determine the exact names, types, and labels before writing queries.

### Metric cardinality

Avoid adding unbounded or sensitive values as metric labels, including:

- Request IDs.
- User or subject IDs.
- API keys.
- Arbitrary resource identifiers.

High-cardinality labels can create excessive time series and increase monitoring-system memory and storage requirements. Prefer bounded dimensions only when they are supported by the instrumentation and useful for diagnosis.

### Interpret decisions separately from transport failures

A traffic-control decision with status `REJECTED` is an evaluated decision, not necessarily an HTTP or application error. Track decision outcomes separately from HTTP status codes, exceptions, and dependency failures.

## 4. Prometheus and other metrics backends

If the consumer application uses Prometheus, configure its Spring Boot metrics integration and expose the Prometheus endpoint through Actuator as appropriate for the application's dependencies and configuration.

A typical endpoint path is:

```text
/actuator/prometheus
```

The actual endpoint is available only if the consumer application includes and configures the relevant Actuator and Prometheus registry dependencies.

Before relying on a scrape configuration:

1. Confirm the consumer application starts with the metrics dependencies.
2. Confirm the configured metrics endpoint responds.
3. Confirm the monitoring system can reach the application.
4. Inspect the collected series and their labels.
5. Build queries using the names and types actually exposed by the application.

Do not copy legacy gateway scrape targets or assume fixed local ports. Configure scrape targets for the consumer application's deployment topology.

## 5. Dashboards and alerting

Dashboards should reflect the actual application and workload. Useful panels may include:

| Area | Questions to answer |
|---|---|
| Application health | Are application instances healthy and ready? |
| Traffic decisions | How many requests are allowed or rejected? |
| Decision latency | Is evaluation latency changing or breaching the application's SLO? |
| Capacity | Is quota exhaustion increasing? |
| Lease coordination | Are lease operations succeeding and completing within expected time? |
| Redis | Is Redis reachable and responding within expected latency? |
| Errors | Are application exceptions or dependency failures increasing? |

Configure alert thresholds from measured workload behavior and service objectives rather than copying arbitrary values.

The library does not provision Prometheus, Grafana, dashboards, alert rules, or monitoring infrastructure.

## 6. Distributed tracing

Micrometer Observation integration allows relevant library operations to participate in the consumer application's observation and tracing setup.

The consumer application must configure the tracing bridge, exporter, endpoint, sampling, and backend. The library does not require Jaeger or another particular tracing backend.

When tracing is enabled, exercise representative request paths and inspect the traces produced by the actual application. Confirm which library operations appear and whether their parent-child relationships provide the detail needed for diagnosis.

Potential areas to investigate include:

- Overall traffic evaluation.
- Policy lookup.
- Quota evaluation.
- Lease allocation and consumption when those paths execute.
- Redis-backed operations when using the Redis integration.

These are useful investigation targets; do not assume every item is emitted as a named span in every configuration. Observation names and trace structure should be confirmed from the current implementation and runtime output.

### Sampling

Choose a sampling strategy based on request volume, diagnostic requirements, and telemetry cost. Sampling every request may be useful for local debugging, but can be expensive at production traffic levels.

### Sensitive data

Avoid placing API keys, credentials, raw request payloads, or sensitive user identifiers in span attributes or logs. Review the telemetry emitted by the consumer application and its dependencies.

## 7. Redis operational monitoring

For applications using the Redis starter, monitor Redis as a critical external dependency.

At minimum, consider:

- Redis availability and connection errors.
- Command latency and timeout rates.
- Memory utilization and eviction behavior.
- Connection usage and saturation.
- Replication and failover health where configured.
- Application behavior during Redis interruption and recovery.

The library's Redis-backed coordination uses shared Redis state, but it does not provision or operate Redis infrastructure. Redis atomic scripts do not, by themselves, provide high availability or durability.

Validate outage behavior in the target environment. Do not assume the declared `FAIL_OPEN` or `FAIL_CLOSED` setting implements automatic fallback in the current v2 runtime.

See [Redis Operations](../operations/redis-operations.md) and [Failure Handling](../architecture/failure-handling.md).

## 8. Troubleshooting

### Metrics endpoint is unavailable

Check:

1. The consumer application includes the required Actuator and metrics registry dependencies.
2. The relevant endpoint is exposed in the application configuration.
3. The application is running and reachable from the monitoring system.
4. Endpoint access is not blocked by application security or network rules.
5. Application logs contain no startup or exporter configuration errors.

### No traffic-control metrics appear

Check that the selected starter and implementation include the relevant instrumentation, and that requests are reaching the code paths expected to record it. Inspect the meter registry and actual endpoint output rather than relying on assumed metric names.

### Traces are missing

Check:

1. The consumer application's tracing dependencies and exporter configuration.
2. The configured OTLP or other tracing endpoint.
3. Network connectivity from the application to the tracing backend.
4. Sampling configuration.
5. Whether the test request exercised an instrumented code path.
6. Application logs for exporter errors.

### Redis-related telemetry is missing

Not every traffic evaluation necessarily performs a Redis operation. Redis-related observations can appear only when the relevant Redis-backed code path executes. Confirm that the application uses the Redis starter and that the test exercises the operation being investigated.

## 9. Operational recommendations

Before production use:

- Configure health checks appropriate to the consumer application's deployment.
- Monitor decision outcomes separately from transport errors.
- Inspect actual metric names, types, and labels before creating dashboards.
- Set alert thresholds from measured behavior and service objectives.
- Monitor Redis as an external dependency when using the Redis starter.
- Select an appropriate trace sampling strategy.
- Avoid sensitive data and high-cardinality identifiers in telemetry.
- Define retention and access controls for metrics, traces, and logs.
- Test observability during application and Redis failure scenarios.

Metrics, traces, and logs provide complementary views. Together, they help investigate traffic-control behavior, performance changes, and distributed coordination failures.

## Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Deployment](deployment.md)
- [Redis Operations](../operations/redis-operations.md)
- [Production Checklist](../operations/production-checklist.md)
