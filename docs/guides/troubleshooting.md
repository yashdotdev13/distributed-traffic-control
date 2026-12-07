# Troubleshooting Guide

This guide helps diagnose common issues when running, testing, and operating Distributed Traffic Control.

The troubleshooting steps cover the Spring Boot application, Redis coordination, distributed leases, Docker Compose, and the observability stack.

## 1. Application startup issues

### Application fails to start

**Symptoms:**
- Spring Boot exits during startup.
- The gateway container repeatedly restarts.
- The application does not become healthy.

**Check application logs:**

```powershell
docker compose logs --tail=100 gateway-1
```

For all gateway instances:

```powershell
docker compose logs --tail=100
```

If running the application outside Docker:

```powershell
.\mvnw.cmd spring-boot:run
```

Check the following:

- Java 21 is installed.
- Required environment variables are configured.
- Redis is reachable.
- The configured application port is available.
- Application configuration values pass validation.

### Global capacity bootstrap fails

The application registers initial global capacity during startup through `GlobalCapacityBootstrap`.

The bootstrap process retries failed registration attempts.

Default settings:

```properties
allocation.bootstrap.max-attempts=5
allocation.bootstrap.retry-delay-ms=1000
```

If all attempts fail, startup fails with an `IllegalStateException`.

**Troubleshooting:**

1. Verify Redis is running.
2. Verify the configured Redis hostname and port.
3. Check Redis logs.
4. Inspect the application logs for bootstrap failures.
5. Verify that the configured capacity and policy values are valid.

For the bootstrap configuration, see [Configuration](../getting-started/configuration.md).

## 2. Redis connectivity issues

Redis is a shared coordination dependency.

If a gateway cannot communicate with Redis, Redis-backed policy or coordination operations may fail.

### Check Redis container status

```powershell
docker compose ps redis
```

### Check Redis health

```powershell
docker compose exec redis redis-cli ping
```

Expected response:

```text
PONG
```

### Inspect Redis logs

```powershell
docker compose logs --tail=100 redis
```

### Verify gateway Redis configuration

Check the relevant environment variables:

```text
REDIS_HOST
REDIS_PORT
REDIS_KEY_NAMESPACE
```

For local application execution, the default Redis hostname is `localhost`.

For Docker Compose, the gateway connects using the Redis service hostname:

```text
REDIS_HOST=redis
REDIS_PORT=6379
```

Remember that `localhost` inside a container refers to that container itself, not another Compose service.

### Test Redis connectivity from a gateway container

If the gateway image does not contain `redis-cli`, use a temporary Redis client container on the Compose network or inspect connectivity using the available container tools.

Do not assume that a successful host-side Redis connection proves that gateway containers can reach Redis.

## 3. Gateway health issues

The application exposes:

```text
/actuator/health
```

Check each local gateway:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
Invoke-RestMethod http://localhost:8082/actuator/health
Invoke-RestMethod http://localhost:8083/actuator/health
```

Expected overall status:

```json
{
  "status": "UP"
}
```

The readiness health group includes Redis and the application readiness state.

If a gateway is unhealthy:

1. Check its container status.
2. Inspect its application logs.
3. Verify Redis connectivity.
4. Check whether its configured port is available.
5. Confirm that the application has completed startup.

### Docker Compose health status

```powershell
docker compose ps
```

Inspect a gateway's recent logs:

```powershell
docker compose logs --since=5m gateway-1
```

A running container does not necessarily mean the application inside it is healthy. Check the health status as well.

## 4. Traffic evaluation issues

The traffic evaluation endpoint is:

```http
POST /api/v1/traffic/evaluate
```

Example request:

```powershell
$body = @{
    requestId = "debug-request-001"
    subject = @{
        subjectId = "debug-user"
        type = "USER"
    }
    resource = "/api/debug"
    requestedAt = (Get-Date).ToUniversalTime().ToString("o")
} | ConvertTo-Json -Depth 5

Invoke-RestMethod `
    -Uri "http://localhost:8081/api/v1/traffic/evaluate" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body
```

### Request returns HTTP 400

Check:

- Required request fields are present.
- The subject object is populated.
- The subject type is valid.
- The request timestamp has the expected format.
- The JSON structure matches the request DTO.

### Traffic evaluation returns `REJECTED`

A rejected traffic decision is not necessarily an application error.

The traffic evaluation API can return HTTP 200 with a decision status of either:

```text
ALLOWED
REJECTED
```

The decision status represents the traffic-control result, not the HTTP transport result.

If a request is rejected, investigate:

1. The active traffic policy.
2. The configured capacity.
3. The quota algorithm.
4. Whether the subject or resource has a more specific policy.
5. Whether the relevant quota or lease capacity is exhausted.

Inspect the response's `reason` and `remainingCapacity` fields to understand the decision.

## 5. Lease allocation issues

Distributed leases allow gateways to obtain and consume portions of shared capacity.

Lease operations are coordinated through Redis using Lua scripts.

### Lease allocation fails

Possible causes include:

- Global capacity has not been registered.
- Available global capacity is insufficient.
- Redis operations are failing.
- The requested allocation is invalid.
- The relevant lease or quota state is no longer valid.

Inspect application logs and the Redis lease observations:

```text
redis.lease.acquire
redis.lease.consume
redis.lease.renew
redis.lease.release
```

### Lease consumption fails

The Redis lease consumption script distinguishes several failure conditions:

| Result code | Meaning |
|---|---|
| `-1` | Lease does not exist |
| `-2` | Lease belongs to another node |
| `-3` | Lease has expired |
| `-4` | Lease has no remaining capacity |

When investigating a consumption failure, check the lease ID, owning node, expiration time, and remaining capacity.

### Expired leases

Expired lease capacity is reclaimed by the Redis acquisition script.

The implementation does not use a dedicated background worker for expired lease reclamation.

Consequently, expired leases are reclaimed when a subsequent acquisition operation performs the cleanup.

Do not assume that an expired lease is immediately removed at the exact expiration timestamp.

## 6. Gateway node identity issues

Every gateway must have a unique node identifier.

Example:

```text
NODE_ID=gateway-1
NODE_ID=gateway-2
NODE_ID=gateway-3
```

Node identity is used when validating lease ownership.

If multiple gateway instances use the same node ID, ownership checks may no longer distinguish those instances correctly.

Verify the effective `NODE_ID` configuration for every gateway.

## 7. Docker Compose issues

### Container is not running

Check all services:

```powershell
docker compose ps -a
```

Inspect logs:

```powershell
docker compose logs --tail=100
```

### Application image is missing

Build the application image:

```powershell
docker compose build
```

Start the services:

```powershell
docker compose up -d
```

### Port already in use

The local environment uses these host ports:

| Service | Host port |
|---|---:|
| Gateway 1 | 8081 |
| Gateway 2 | 8082 |
| Gateway 3 | 8083 |
| Redis | 6379 |
| Jaeger UI | 16686 |
| Prometheus | 9090 |
| Grafana | 3000 |

Check whether a port is already occupied:

```powershell
Get-NetTCPConnection -LocalPort 8081 -ErrorAction SilentlyContinue
```

Repeat with the relevant port.

Stop the conflicting process or adjust the host port mapping in the Compose configuration.

### Restart a gateway

```powershell
docker compose restart gateway-1
```

### Recreate the environment

```powershell
docker compose down
docker compose up -d --build
```

**Warning:** Avoid `docker compose down -v` unless you intentionally want to remove the associated volumes and their stored data.

## 8. Prometheus issues

Prometheus is available locally at:

```text
http://localhost:9090
```

Open the targets page:

```text
http://localhost:9090/targets
```

If a gateway target is down:

1. Check whether the gateway is running.
2. Verify its health endpoint.
3. Verify the Prometheus scrape configuration.
4. Confirm that Prometheus can reach the gateway over the Compose network.
5. Inspect Prometheus logs.

```powershell
docker compose logs --tail=100 prometheus
```

The application metrics endpoint is:

```text
/actuator/prometheus
```

Test it directly:

```powershell
Invoke-WebRequest http://localhost:8081/actuator/prometheus
```

## 9. Grafana issues

Grafana is available at:

```text
http://localhost:3000
```

If dashboards show no data:

- Confirm that Prometheus is running.
- Confirm that Prometheus targets are healthy.
- Verify the Grafana Prometheus datasource.
- Check whether the queried metric exists in Prometheus.
- Verify the selected dashboard time range.

Inspect Grafana logs:

```powershell
docker compose logs --tail=100 grafana
```

The project provisions its datasource and dashboard configuration through the files under:

```text
monitoring/grafana/
```

## 10. Jaeger and tracing issues

Jaeger is available at:

```text
http://localhost:16686
```

If no traces appear:

1. Confirm that Jaeger is running.
2. Verify the OTLP endpoint configured in the gateway.
3. Check gateway and Jaeger logs.
4. Generate a request that exercises an instrumented operation.
5. Verify the selected service and time range in Jaeger.

The Docker Compose OTLP HTTP endpoint is:

```text
http://jaeger:4318/v1/traces
```

Inspect logs:

```powershell
docker compose logs --tail=100 jaeger
docker compose logs --tail=100 gateway-1
```

The local tracing sampling probability defaults to `1.0`.

A missing Redis lease span does not automatically mean tracing is broken. The corresponding Redis operation must actually execute for that observation to be recorded.

## 11. Gateway failure and recovery

The AWS deployment was tested by stopping one gateway instance.

The Application Load Balancer marked the stopped gateway unhealthy, while the remaining healthy gateways continued serving traffic.

After restarting the failed instance, it became healthy and returned to the target group.

When reproducing gateway failure locally:

1. Start the complete Compose environment.
2. Verify all three gateway health endpoints.
3. Stop one gateway container.
4. Verify the remaining gateways are healthy.
5. Send traffic to the remaining gateways.
6. Restart the stopped gateway.
7. Verify that it becomes healthy again.

For example:

```powershell
docker compose stop gateway-2
```

Check the remaining gateways:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
Invoke-RestMethod http://localhost:8083/actuator/health
```

Restart the failed gateway:

```powershell
docker compose start gateway-2
```

Check its health:

```powershell
Invoke-RestMethod http://localhost:8082/actuator/health
```

This local procedure tests gateway process availability. It does not reproduce the AWS load balancer's health-check and routing behavior.

## 12. Useful diagnostic commands

| Task | Command |
|---|---|
| List containers | `docker compose ps -a` |
| Follow all logs | `docker compose logs -f` |
| Inspect Redis logs | `docker compose logs redis` |
| Redis ping | `docker compose exec redis redis-cli ping` |
| Restart a gateway | `docker compose restart gateway-1` |
| Rebuild images | `docker compose build` |
| Start services | `docker compose up -d` |
| Stop services | `docker compose down` |
| Check application health | `Invoke-RestMethod http://localhost:8081/actuator/health` |
| Check Prometheus | `Invoke-WebRequest http://localhost:8081/actuator/prometheus` |

## 13. When the issue remains unresolved

When reporting an issue, include:

- The exact command or request that failed.
- The complete error message.
- Relevant application logs.
- Docker Compose service status.
- Whether Redis is reachable.
- Whether the failure affects one gateway or all gateways.
- Whether the issue is reproducible.

Avoid sharing credentials, access tokens, API keys, private endpoints, or sensitive production data in issue reports.

## 14. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Deployment](deployment.md)
- [Monitoring](monitoring.md)
- [Redis Operations](../operations/redis-operations.md)