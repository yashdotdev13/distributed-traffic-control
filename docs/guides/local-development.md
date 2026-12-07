# Local Development

This guide explains how to set up Distributed Traffic Control for local development, run the application, execute automated tests, and inspect its observability components.

The project uses Java 21, Spring Boot, Maven, Redis, and Docker Compose.

## 1. Prerequisites

Install the following tools before starting:

| Tool | Purpose |
|---|---|
| Java 21 (JDK) | Compile and run the application |
| Git | Clone and manage the repository |
| Docker Desktop | Run Redis and supporting services |
| Docker Compose V2 | Start the distributed local environment |
| IDE | IntelliJ IDEA, Eclipse, or VS Code with Java support |

Verify the installations:

```powershell
java -version
git --version
docker --version
docker compose version
```

The project includes a Maven Wrapper, so a separate Maven installation is not required.

## 2. Clone the repository

```powershell
git clone https://github.com/yashdotdev13/distributed-traffic-control.git

cd distributed-traffic-control
```

Verify the repository structure:

```powershell
Get-ChildItem
```

Important project directories include:

```text
distributed-traffic-control/
├── .github/
├── .mvn/
├── docs/
├── monitoring/
├── scripts/
├── src/
│   ├── main/
│   └── test/
├── .env.example
├── Dockerfile
├── docker-compose.yml
├── mvnw
└── pom.xml
```

## 3. Configure the local environment

The project provides `.env.example` with environment variables used by Docker Compose.

Create your local environment file:

```powershell
Copy-Item .env.example .env
```

The default resource limits include:

```dotenv
GATEWAY_CPUS=1.0
GATEWAY_MEMORY=512M
REDIS_MEMORY=256M
```

You can adjust these values according to your development machine.

Do not commit local secrets or machine-specific configuration.

For application-level properties such as Redis host, gateway node ID, lease duration, and capacity, see [Configuration](../getting-started/configuration.md).

## 4. Run the automated test suite

The project uses Maven, JUnit, and Testcontainers.

Run the complete verification lifecycle:

**Windows PowerShell**

```powershell
.\mvnw.cmd -B verify
```

**Linux/macOS**

```bash
./mvnw -B verify
```

The `verify` lifecycle executes the configured Maven build and test phases.

Docker must be available for tests that use Testcontainers.

### Useful Maven commands

Compile the application:

```powershell
.\mvnw.cmd -B compile
```

Run tests:

```powershell
.\mvnw.cmd -B test
```

Package the application:

```powershell
.\mvnw.cmd -B package
```

Run the complete verification lifecycle:

```powershell
.\mvnw.cmd -B verify
```

Clean generated build output:

```powershell
.\mvnw.cmd clean
```

Test reports are generated under:

```text
target/surefire-reports/
target/failsafe-reports/
```

The exact report directory depends on the Maven test plugin and execution phase.

## 5. Start the local infrastructure

Redis is required for distributed coordination. Jaeger, Prometheus, and Grafana provide local observability.

Start the dependencies:

```powershell
docker compose up -d redis jaeger
```

Check their status:

```powershell
docker compose ps
```

Redis exposes port `6379` to the host. Jaeger exposes its UI on port `16686` and OTLP ports `4317` and `4318`.

### Verify Redis

```powershell
docker compose exec redis redis-cli ping
```

Expected response:

```text
PONG
```

## 6. Run the Spring Boot application locally

Once Redis is running, start the application using the Maven Wrapper:

```powershell
.\mvnw.cmd spring-boot:run
```

The default application port is `8081`.

The default local configuration connects to:

```text
Redis host: localhost
Redis port: 6379
Node ID:    local-node
```

The application also uses the configured OTLP endpoint for trace export. If Jaeger is running through Docker Compose, the default local endpoint is available at:

```text
http://localhost:4318/v1/traces
```

Check application health:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Stop the application using `Ctrl+C`.

## 7. Run the distributed Docker Compose environment

For multi-gateway development, use the complete Compose environment.

Build the application image:

```powershell
docker compose build
```

Start all services:

```powershell
docker compose up -d
```

Inspect running services:

```powershell
docker compose ps
```

The local environment includes:

| Service | Host port | Purpose |
|---|---:|---|
| Gateway 1 | `8081` | Traffic evaluation |
| Gateway 2 | `8082` | Traffic evaluation |
| Gateway 3 | `8083` | Traffic evaluation |
| Redis | `6379` | Distributed coordination |
| Jaeger | `16686` | Distributed tracing UI |
| Prometheus | `9090` | Metrics collection |
| Grafana | `3000` | Metrics dashboards |

Each gateway receives a distinct node ID while sharing the same Redis instance.

Check gateway health:

```powershell
$ports = 8081, 8082, 8083

foreach ($port in $ports) {
    Write-Output "`nGateway on port $port"
    Invoke-RestMethod "http://localhost:$port/actuator/health"
}
```

For request examples and the smoke-test script, see [Quick Start](../getting-started/quick-start.md).

## 8. Inspect application logs

View logs for all Compose services:

```powershell
docker compose logs
```

Follow gateway logs:

```powershell
docker compose logs -f gateway-1
```

Inspect a specific gateway:

```powershell
docker compose logs --since=5m gateway-2
```

Inspect Redis logs:

```powershell
docker compose logs redis
```

Inspect Jaeger logs:

```powershell
docker compose logs jaeger
```

These commands are useful when investigating startup failures, Redis connectivity, and distributed request behavior.

## 9. Work with observability tools

The local environment includes three observability components.

### Prometheus

Open:

```text
http://localhost:9090
```

The application exposes Prometheus metrics through:

```text
/actuator/prometheus
```

Important application metrics include:

```text
traffic_control_decision_duration_seconds
traffic_control_decisions_total
traffic_control_lease_allocations_total
traffic_control_quota_exhausted_total
```

### Grafana

Open:

```text
http://localhost:3000
```

Grafana provides dashboards for inspecting application metrics.

### Jaeger

Open:

```text
http://localhost:16686
```

Select the `distributed-traffic-control` service and inspect traces.

To generate traces, send requests to the traffic evaluation endpoint:

```text
POST http://localhost:8081/api/v1/traffic/evaluate
```

See [Monitoring](monitoring.md) for instrumentation details and troubleshooting.

## 10. Useful development workflows

### Rebuild the application image

After changing application code:

```powershell
docker compose build
docker compose up -d --force-recreate
```

### Restart a gateway

```powershell
docker compose restart gateway-1
```

### Stop the local environment

```powershell
docker compose down
```

### Remove containers and volumes

```powershell
docker compose down -v
```

**Warning:** Removing volumes can delete persistent data associated with the Compose services. Use this command only when you intentionally want to reset the local environment.

## 11. Troubleshooting

### Redis connection refused

Verify that Redis is running:

```powershell
docker compose ps redis
```

Check Redis connectivity:

```powershell
docker compose exec redis redis-cli ping
```

When running the application directly on the host, use `localhost` as the Redis host. When running inside Compose, use the service hostname `redis`.

### Docker containers are unhealthy

Inspect service status:

```powershell
docker compose ps
```

Inspect gateway logs:

```powershell
docker compose logs --tail=100 gateway-1
```

Inspect Redis logs:

```powershell
docker compose logs --tail=100 redis
```

### Port already in use

Check whether a process is listening on a required port:

```powershell
Get-NetTCPConnection -LocalPort 8081 -State Listen
```

Replace the port number to inspect another service.

Stop or reconfigure the conflicting process before starting the environment again.

### Testcontainers cannot start

Verify that Docker Desktop is running:

```powershell
docker info
```

Then retry:

```powershell
.\mvnw.cmd -B verify
```

### Jaeger displays no traces

Check that:

1. The Jaeger container is running.
2. The gateway has the correct OTLP endpoint.
3. The request reaches an instrumented application operation.
4. The Jaeger UI is displaying the `distributed-traffic-control` service.

For additional guidance, see [Troubleshooting](troubleshooting.md).

## 12. Development recommendations

When working on the project:

- Run the relevant tests before committing changes.
- Run `.\mvnw.cmd -B verify` before submitting a pull request.
- Keep gateway node IDs unique in distributed deployments.
- Use Redis-backed integration tests for distributed coordination behavior.
- Avoid adding high-cardinality or sensitive identifiers to trace attributes.
- Update documentation when changing public APIs, configuration, or architecture.
- Keep generated build output and local environment files out of Git.

## 13. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Monitoring](monitoring.md)
- [Troubleshooting](troubleshooting.md)
- [Contributing](../contributing.md)