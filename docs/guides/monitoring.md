# Monitoring and Observability

This guide explains how to monitor Distributed Traffic Control using Spring Boot Actuator, Micrometer, Prometheus, Grafana, and OpenTelemetry.

The observability setup covers two important aspects of the system:

- **Metrics:** Understand application behavior through numerical measurements such as request decisions, latency, and lease allocations.
- **Distributed traces:** Understand the execution path of a request and identify time spent in different operations, including Redis-backed coordination.

## 1. Observability architecture

The application uses Micrometer for application instrumentation, Prometheus for metrics collection, Grafana for visualization, and Jaeger for distributed tracing.

```mermaid
flowchart TB
    subgraph Application["Spring Boot Gateway Instances"]
        A1["Gateway 1"]
        A2["Gateway 2"]
        A3["Gateway 3"]
        Actuator["Spring Boot Actuator"]
        Metrics["Micrometer Metrics"]
        Observation["Micrometer Observation"]
        
        A1 --> Actuator
        A2 --> Actuator
        A3 --> Actuator
        
        Actuator --> Metrics
        A1 --> Observation
        A2 --> Observation
        A3 --> Observation
    end

    Prometheus["Prometheus"]
    Grafana["Grafana"]
    OTLP["OTLP Export"]
    Jaeger["Jaeger"]

    Metrics --> Prometheus
    Prometheus --> Grafana

    Observation --> OTLP
    OTLP --> Jaeger
```

### Responsibilities

| Component | Responsibility |
|---|---|
| Spring Boot Actuator | Exposes health and monitoring endpoints |
| Micrometer | Instruments application metrics and observations |
| Prometheus | Scrapes and stores metrics |
| Grafana | Visualizes collected metrics |
| OpenTelemetry | Exports distributed traces through OTLP |
| Jaeger | Stores and visualizes traces |

The metrics and tracing pipelines are separate:

- Prometheus scrapes metrics exposed through the Actuator Prometheus endpoint.
- OpenTelemetry exports distributed traces to Jaeger through OTLP.
- OTLP metrics export is disabled in the current application configuration.

## 2. Spring Boot Actuator

Spring Boot Actuator provides operational endpoints for monitoring the application.

The project exposes the following endpoints:

| Endpoint | Purpose |
|---|---|
| `/actuator/health` | Overall application health |
| `/actuator/info` | Application information |
| `/actuator/prometheus` | Prometheus metrics |

The relevant application configuration is:

```properties
management.endpoints.web.exposure.include=health,info,prometheus
management.endpoint.health.probes.enabled=true
management.endpoint.health.group.readiness.include=readinessState,redis
management.endpoint.health.show-details=never
```

### Health check

Check the health of a gateway:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Expected response:

```json
{
  "status": "UP"
}
```

In the local distributed environment, the three gateway endpoints are:

```text
http://localhost:8081/actuator/health
http://localhost:8082/actuator/health
http://localhost:8083/actuator/health
```

### Readiness

The readiness health group includes:

- `readinessState`
- `redis`

This is important because a gateway that cannot access Redis may not be able to perform its distributed coordination operations correctly.

The health endpoint is also used by the Docker Compose gateway health checks.

## 3. Application metrics with Micrometer

The application uses Micrometer to record operational metrics around traffic decisions and lease allocation.

The metrics help understand:

- Traffic decision throughput.
- Allowed and rejected requests.
- Decision processing latency.
- Quota exhaustion.
- Lease allocation attempts.
- Successful lease allocations.
- Failed lease allocations.

### Important application metrics

| Metric | Purpose |
|---|---|
| `traffic_control_decision_duration_seconds` | Measures traffic decision duration |
| `traffic_control_decisions_total` | Tracks traffic decisions |
| `traffic_control_lease_allocations_total` | Tracks lease allocation activity |
| `traffic_control_quota_exhausted_total` | Tracks quota exhaustion |

The application also records decision outcomes and lease allocation outcomes through its metrics instrumentation.

Metric names exposed by Prometheus may include Micrometer-specific suffixes depending on the meter type and exposition format.

### Why these metrics matter

**Decision throughput**

Helps understand how many traffic evaluation operations the application processes over time.

**Allowed versus rejected decisions**

Helps identify whether traffic is being rejected because of quota exhaustion or other decision outcomes.

**Decision latency**

Helps identify changes in the time required to evaluate traffic requests.

**Lease allocation activity**

Helps understand how frequently gateways need additional capacity from the distributed coordination layer.

**Quota exhaustion**

Helps identify workloads that repeatedly reach their configured capacity limits.

### Metric cardinality

The project intentionally avoids high-cardinality identifiers in metric labels.

Avoid using values such as:

- Request IDs.
- User IDs.
- Subject IDs.
- API keys.
- Arbitrary resource identifiers.

Adding unique values as labels can create a large number of time series and increase Prometheus memory and storage requirements.

Prefer bounded dimensions such as decision status or operation type when those dimensions are supported by the instrumentation.

## 4. Prometheus

Prometheus collects application metrics by scraping the gateway instances.

The metrics endpoint is:

```text
/actuator/prometheus
```

For local development:

```text
http://localhost:8081/actuator/prometheus
http://localhost:8082/actuator/prometheus
http://localhost:8083/actuator/prometheus
```

### Start Prometheus

From the project root:

```powershell
docker compose up -d
```

Check the running services:

```powershell
docker compose ps
```

Prometheus is exposed at:

```text
http://localhost:9090
```

### Verify scrape targets

Open:

```text
http://localhost:9090/targets
```

The gateway targets should appear in the Prometheus target list.

Verify that the targets are healthy and successfully being scraped.

### Query metrics

Open the Prometheus expression browser:

```text
http://localhost:9090
```

You can enter the application's metric names to inspect their collected values.

For example:

```promql
traffic_control_decisions_total
```

To inspect quota exhaustion:

```promql
traffic_control_quota_exhausted_total
```

To inspect lease allocation activity:

```promql
traffic_control_lease_allocations_total
```

These are example metric selectors. The exact query behavior depends on the meter type and the series exposed by the running application.

## 5. Grafana

Grafana provides dashboards for visualizing the metrics collected by Prometheus.

The Docker Compose configuration provisions:

- Prometheus datasource configuration.
- Dashboard provider configuration.
- Dashboard JSON files.

The relevant repository directories are:

```text
monitoring/
└── grafana/
    ├── provisioning/
    │   ├── datasources/
    │   └── dashboards/
    └── dashboards/
```

### Open Grafana

```text
http://localhost:3000
```

The Grafana service is exposed through Docker Compose on port `3000`.

The project mounts its datasource, dashboard provisioning, and dashboard files into the Grafana container.

Use the configured datasource to inspect application metrics.

### Useful dashboard signals

A useful monitoring dashboard should make the following behaviors visible:

| Signal | What it helps identify |
|---|---|
| Traffic decisions | Overall application activity |
| Allowed decisions | Successfully admitted traffic |
| Rejected decisions | Traffic denied by the decision engine |
| Decision duration | Changes in processing latency |
| Lease allocations | Distributed capacity allocation activity |
| Quota exhaustion | Capacity pressure |

When comparing gateway behavior, inspect the available metrics for each instance rather than assuming traffic is evenly distributed.

## 6. Distributed tracing with OpenTelemetry

Metrics show what is happening over time. Traces help understand how an individual operation moves through the application.

The project uses Spring Boot's Micrometer Observation and OpenTelemetry integration to export traces using the OpenTelemetry Protocol (OTLP).

Jaeger is used as the local trace backend and visualization interface.

### Traffic-decision observations

The application instruments important stages of the traffic-decision workflow.

| Observation | Purpose |
|---|---|
| `traffic.decision` | Overall traffic decision |
| `traffic.policy.lookup` | Policy lookup |
| `traffic.quota.evaluate` | Quota evaluation |
| `traffic.lease.allocate` | Lease allocation request |
| `traffic.lease.consume` | Consumption against an allocated lease |

### Redis lease observations

The Redis lease coordinator records observations around distributed lease operations.

| Observation | Purpose |
|---|---|
| `redis.lease.acquire` | Redis-backed lease acquisition |
| `redis.lease.consume` | Redis-backed lease consumption |
| `redis.lease.renew` | Redis-backed lease renewal |
| `redis.lease.release` | Redis-backed lease release |

These observations help distinguish time spent in the traffic-decision workflow from time spent performing Redis-backed coordination.

An observation is emitted only when its corresponding code path executes. For example, a lease acquisition observation requires a request that reaches the lease-allocation path.

### Implementation locations

The main instrumentation points are:

```text
src/main/java/com/yashdotdev/distributed_traffic_control/
├── traffic/
│   └── TrafficDecisionEngine.java
├── lease/
│   └── RedisLeaseCoordinator.java
└── config/
    └── TrafficControlConfiguration.java
```

`TrafficDecisionEngine` instruments the decision workflow, while `RedisLeaseCoordinator` instruments Redis lease operations.

`TrafficControlConfiguration` supplies the shared `ObservationRegistry` to the relevant components.

This shared registry connects the instrumentation across the application. It allows observations from different components to participate in the same tracing infrastructure.

For example:

- `traffic.decision` helps inspect the overall traffic evaluation workflow.
- `traffic.lease.allocate` helps identify when the workflow enters lease allocation.
- `redis.lease.acquire` helps inspect the Redis-backed acquisition operation.

Together, these observations help narrow down where time is spent when investigating a slow traffic evaluation request.

## 7. Jaeger configuration

The application exports traces to Jaeger using OTLP over HTTP.

The relevant application properties are:

```properties
management.opentelemetry.tracing.export.otlp.endpoint=${OTEL_EXPORTER_OTLP_TRACES_ENDPOINT:http://localhost:4318/v1/traces}

management.tracing.sampling.probability=${TRACING_SAMPLING_PROBABILITY:1.0}

management.otlp.metrics.export.enabled=false
```

For Docker Compose, gateway containers use:

```yaml
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT: http://jaeger:4318/v1/traces
TRACING_SAMPLING_PROBABILITY: "1.0"
```

The hostname `jaeger` resolves to the Jaeger service on the Docker Compose network.

### Jaeger ports

| Port | Purpose |
|---|---|
| 16686 | Jaeger web interface |
| 4317 | OTLP over gRPC |
| 4318 | OTLP over HTTP |

The application uses port `4318` for its configured OTLP HTTP endpoint.

### Sampling probability

The local configuration uses:

```text
TRACING_SAMPLING_PROBABILITY=1.0
```

A sampling probability of `1.0` means every trace is sampled.

This is useful during local development and debugging.

For production deployments, select a sampling strategy appropriate for the traffic volume, cost, and observability requirements.

### Metrics and traces are exported separately

The current configuration uses two separate observability paths:

| Signal | Collection/export mechanism | Backend |
|---|---|---|
| Metrics | Micrometer and Actuator Prometheus endpoint | Prometheus |
| Traces | Micrometer Observation and OpenTelemetry OTLP | Jaeger |

The property:

```properties
management.otlp.metrics.export.enabled=false
```

disables OTLP metrics export.

Therefore, application metrics are collected by Prometheus through scraping, while distributed traces are exported to Jaeger through OTLP.

## 8. Generate and inspect a trace

Start the local environment:

```powershell
docker compose up -d
```

Check the containers:

```powershell
docker compose ps
```

Open Jaeger:

```text
http://localhost:16686
```

Select the application service:

```text
distributed-traffic-control
```

Then select **Find Traces**.

### Generate a traffic evaluation request

Send a request to the traffic evaluation endpoint:

```powershell
$body = @{
    requestId = "trace-test-001"
    subject = @{
        type = "USER"
        subjectId = "demo-user"
    }
    resource = "demo-resource"
    requestedAt = (Get-Date).ToUniversalTime().ToString("o")
} | ConvertTo-Json -Depth 5

Invoke-RestMethod `
    -Uri "http://localhost:8081/api/v1/traffic/evaluate" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body
```

This request exercises the traffic evaluation endpoint.

Depending on the policy and execution path, the trace can contain observations from the traffic-decision workflow and Redis-backed lease operations.

Open the corresponding trace in Jaeger to inspect its available spans and timing information.

**Privacy note:** The example identifiers are only for local testing. Do not add request IDs, subject IDs, API keys, or other sensitive or high-cardinality identifiers as span attributes.

### Current tracing validation

The local Docker Compose environment has been used to verify that:

- The application and Redis services can run in the local environment.
- A traffic evaluation request can be submitted.
- Jaeger is accessible through its local web interface.
- The application service and traces can be viewed in Jaeger.

This confirms that the local tracing pipeline is operational at a basic level.

However, the visibility of individual observations and the complete parent-child span hierarchy should be inspected separately. In particular, validate the expected traffic-decision and Redis lease observations by exercising requests that reach those code paths.

The local Jaeger validation should not be interpreted as confirmation that Jaeger is deployed in the AWS environment. The AWS deployment and local Docker Compose observability setup are separate environments.

## 9. Troubleshooting

### Prometheus targets are down

Check whether the gateway containers are running:

```powershell
docker compose ps
```

Check a gateway's health:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Check whether the metrics endpoint responds:

```powershell
Invoke-WebRequest http://localhost:8081/actuator/prometheus
```

Inspect gateway logs:

```powershell
docker compose logs --since=5m gateway-1
```

Also verify the Prometheus target configuration and ensure the gateway services are reachable from the Prometheus container.

### Grafana does not display metrics

Check:

1. Prometheus is running.
2. Gateway scrape targets are healthy.
3. Prometheus contains the expected metric series.
4. Grafana's provisioned datasource is available.
5. The dashboard queries match the exposed metric names.

### Jaeger shows no traces

Check the service status:

```powershell
docker compose ps
```

Inspect Jaeger logs:

```powershell
docker compose logs --since=5m jaeger
```

Inspect gateway logs:

```powershell
docker compose logs --since=5m gateway-1
```

Verify that the gateway is configured with:

```text
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://jaeger:4318/v1/traces
```

Also verify that the Jaeger OTLP HTTP receiver is reachable and that the request exercised an instrumented code path.

### No Redis lease spans appear

Not every traffic evaluation necessarily performs a lease operation.

A Redis lease observation is emitted only when the corresponding operation executes.

Exercise a request that reaches the lease allocation or consumption path and inspect the resulting trace again.

## 10. Operational recommendations

For a production deployment:

- Use a sampling strategy suitable for the expected request volume.
- Monitor gateway health and readiness.
- Alert on sustained increases in decision latency.
- Monitor rejected decisions and quota exhaustion.
- Track lease allocation failures.
- Monitor Redis connectivity and availability.
- Avoid high-cardinality metric labels.
- Avoid sensitive identifiers in traces.
- Configure retention for metrics, traces, and logs.
- Define alert thresholds based on observed workload behavior.

Metrics, traces, and logs provide complementary views of the system. Using them together makes it easier to investigate performance issues and distributed coordination failures.

## 11. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Deployment](deployment.md)
- [Benchmark and Validation](../benchmarks/benchmark-and-validation.md)
- [Troubleshooting](troubleshooting.md)
