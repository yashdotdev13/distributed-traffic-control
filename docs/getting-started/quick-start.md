# Quick Start

This guide walks through a complete local traffic-evaluation workflow using the distributed gateway environment.

By the end, you will have:

- Started three gateway instances.
- Submitted a traffic-evaluation request.
- Inspected the traffic decision.
- Executed the repository's deployment smoke test.
- Explored the monitoring and tracing interfaces.

## 1. Start the environment

First, build the application image:

```powershell
docker build -t distributed-traffic-control:latest .
```

Start the distributed environment:

```powershell
docker compose up -d
```

Verify the running services:

```powershell
docker compose ps
```

Wait until the gateway instances report healthy status.

The three gateway instances are accessible through:

| Instance | Base URL |
|---|---|
| Gateway 1 | `http://localhost:8081` |
| Gateway 2 | `http://localhost:8082` |
| Gateway 3 | `http://localhost:8083` |

## 2. Verify gateway health

Check the first gateway:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Expected health status:

```json
{
  "status": "UP"
}
```

Repeat the health check against ports `8082` and `8083` to verify the other instances.

## 3. Submit your first traffic-evaluation request

The traffic evaluation API is:

```http
POST /api/v1/traffic/evaluate
Content-Type: application/json
```

The request accepts the following fields:

| Field | Description |
|---|---|
| `requestId` | Identifier for the evaluation request |
| `subject.subjectId` | Identifier of the subject being evaluated |
| `subject.type` | Subject category |
| `resource` | Resource associated with the request |
| `requestedAt` | Request timestamp in ISO-8601 format |

For your first request, use PowerShell:

```powershell
$body = @{
    requestId = "quick-start-001"
    subject = @{
        subjectId = "demo-user"
        type = "USER"
    }
    resource = "/api/smoke-test"
    requestedAt = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ss.fffZ")
} | ConvertTo-Json -Depth 5

$response = Invoke-RestMethod `
    -Uri "http://localhost:8081/api/v1/traffic/evaluate" `
    -Method POST `
    -ContentType "application/json" `
    -Body $body

$response | Format-List
```

The API evaluates the request and returns a traffic decision.

## 4. Understand the response

The response contains three fields:

| Field | Description |
|---|---|
| `status` | Traffic decision: `ALLOWED` or `REJECTED` |
| `reason` | Explanation associated with the decision |
| `remainingCapacity` | Remaining capacity reported by the decision engine |

A response has the following structure:

```json
{
  "status": "ALLOWED",
  "reason": "<decision reason>",
  "remainingCapacity": 9
}
```

The example illustrates the response structure, not a guaranteed decision or capacity value. The actual result depends on the configured policy and current quota state.

### HTTP status versus traffic decision

An important distinction in this project is that an application-level rejection is not necessarily an HTTP error.

For example:

- HTTP `200` with `ALLOWED`: the evaluation succeeded and traffic was permitted.
- HTTP `200` with `REJECTED`: the evaluation succeeded but traffic was denied by the quota decision.

Clients should inspect the response's `status` field rather than treating every HTTP `200` as permission to proceed.

## 5. Test multiple gateway instances

Submit requests through different gateway instances:

```powershell
$gateways = @(
    "http://localhost:8081",
    "http://localhost:8082",
    "http://localhost:8083"
)

foreach ($gateway in $gateways) {
    $body = @{
        requestId = "multi-gateway-$([guid]::NewGuid())"
        subject = @{
            subjectId = "demo-user"
            type = "USER"
        }
        resource = "/api/smoke-test"
        requestedAt = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ss.fffZ")
    } | ConvertTo-Json -Depth 5

    $result = Invoke-RestMethod `
        -Uri "$gateway/api/v1/traffic/evaluate" `
        -Method POST `
        -ContentType "application/json" `
        -Body $body

    [PSCustomObject]@{
        Gateway          = $gateway
        Status           = $result.status
        Reason           = $result.reason
        RemainingCapacity = $result.remainingCapacity
    }
}
```

Each request is submitted to a different gateway instance.

The instances share Redis-backed coordination state. This is the foundation for enforcing shared quota capacity across multiple application instances.

## 6. Run the deployment smoke test

The repository includes a PowerShell smoke-test script that checks:

1. Gateway health.
2. Traffic evaluation.
3. The response decision status.
4. The presence of the decision reason.
5. The validity of `remainingCapacity`.

Run it against Gateway 1:

```powershell
.\scripts\smoke-test.ps1 -BaseUrl "http://localhost:8081"
```

To test another instance:

```powershell
.\scripts\smoke-test.ps1 -BaseUrl "http://localhost:8082"
```

A successful execution prints individual `[PASS]` messages and finishes with:

```text
Smoke test completed successfully.
```

The smoke test accepts either `ALLOWED` or `REJECTED`, because both are valid traffic-evaluation outcomes.

## 7. Explore observability

The local environment includes monitoring and tracing components.

| Component | URL | What to explore |
|---|---|---|
| Prometheus | `http://localhost:9090` | Application metrics |
| Grafana | `http://localhost:3000` | Monitoring dashboards |
| Jaeger | `http://localhost:16686` | Distributed traces |

The application exposes Prometheus metrics through its Actuator integration. Prometheus is configured to scrape the gateway instances.

Jaeger receives distributed traces through the OpenTelemetry OTLP exporter.

For more information, see the [Monitoring Guide](../guides/monitoring.md).

## 8. Inspect application logs

Follow logs from all gateway instances:

```powershell
docker compose logs -f gateway-1 gateway-2 gateway-3
```

Inspect Redis logs:

```powershell
docker compose logs -f redis
```

These logs are useful when investigating connectivity, lease allocation, and application startup issues.

## 9. Stop the environment

Stop the local environment:

```powershell
docker compose down
```

This stops and removes the containers and Compose network.

## Where to go next

- [Configuration](configuration.md) — understand the application configuration.
- [Architecture Overview](../architecture/overview.md) — understand the major system components.
- [Distributed Coordination](../architecture/distributed-coordination.md) — explore shared quota coordination.
- [Lease Lifecycle](../architecture/lease-lifecycle.md) — understand lease allocation and reclamation.
- [Monitoring](../guides/monitoring.md) — explore metrics and distributed tracing.