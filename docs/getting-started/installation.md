# Installation

This guide explains how to prepare your development environment and run Distributed Traffic Control locally using Docker Compose.

## Prerequisites

Make sure the following tools are installed.

| Tool | Requirement | Purpose |
|---|---|---|
| Git | Installed | Clone the repository |
| Java | JDK 21 | Run and build the application locally |
| Docker | Docker Engine or Docker Desktop | Build and run containers |
| Docker Compose | Compose V2 | Start the distributed environment |

**Optional tools**

- An IDE such as IntelliJ IDEA for Java development.
- PowerShell for running the provided Windows scripts.
- k6 for load testing.

Verify your installations:

```powershell
git --version
java -version
docker --version
docker compose version
```

For local Maven development, verify that Java reports version 21.

## Clone the repository

Clone the project:

```powershell
git clone https://github.com/yashdotdev13/distributed-traffic-control.git
```

Navigate into the repository:

```powershell
cd distributed-traffic-control
```

## Configure environment variables

The repository provides an `.env.example` file containing optional Docker Compose configuration.

Create your local environment file:

```powershell
Copy-Item .env.example .env
```

The example configuration contains:

```dotenv
# Image versions
REDIS_VERSION=7.4
JAEGER_VERSION=2.22.0
PROMETHEUS_VERSION=v3.13.4
GRAFANA_VERSION=13.2.4

# Gateway resource limits
GATEWAY_CPUS=1.0
GATEWAY_MEMORY=512M

# Redis resource limits
REDIS_MEMORY=256M
```

These variables override the defaults defined in `docker-compose.yml`.

You can keep the provided values for the initial local setup.

## Build the application image

The Dockerfile uses a multi-stage build:

1. **Build stage:** Uses Eclipse Temurin JDK 21 to download dependencies and package the Spring Boot application.
2. **Runtime stage:** Uses Eclipse Temurin JRE 21 and copies only the packaged application.

The runtime container runs as a non-root user with UID and GID `10001`.

Build the Docker image from the repository root:

```powershell
docker build -t distributed-traffic-control:latest .
```

Wait for the build to finish successfully before proceeding.

## Start the distributed environment

Start all services in detached mode:

```powershell
docker compose up -d
```

Docker Compose starts:

- Redis for shared quota and lease coordination.
- Three gateway instances.
- Jaeger for distributed tracing.
- Prometheus for metrics collection.
- Grafana for dashboards.

Check the service status:

```powershell
docker compose ps
```

The gateway instances are exposed on separate host ports:

| Gateway | Host address |
|---|---|
| Gateway 1 | `http://localhost:8081` |
| Gateway 2 | `http://localhost:8082` |
| Gateway 3 | `http://localhost:8083` |

## Access supporting services

Once the corresponding services are running, their local endpoints are:

| Service | URL | Purpose |
|---|---|---|
| Gateway 1 | `http://localhost:8081` | First gateway instance |
| Gateway 2 | `http://localhost:8082` | Second gateway instance |
| Gateway 3 | `http://localhost:8083` | Third gateway instance |
| Redis | `localhost:6379` | Shared coordination state |
| Jaeger UI | `http://localhost:16686` | Distributed traces |
| Prometheus | `http://localhost:9090` | Metrics |
| Grafana | `http://localhost:3000` | Monitoring dashboards |

## Verify application health

The gateway containers have Docker health checks configured against:

```text
/actuator/health
```

Inspect their health status:

```powershell
docker compose ps
```

You can also inspect an individual gateway:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Repeat for ports `8082` and `8083`.

A healthy application should report an `UP` status.

## View application logs

To inspect logs from all services:

```powershell
docker compose logs -f
```

To inspect a specific gateway:

```powershell
docker compose logs -f gateway-1
```

You can replace `gateway-1` with `gateway-2`, `gateway-3`, or another service name.

## Stop the environment

Stop and remove the containers and Compose network:

```powershell
docker compose down
```

To also remove the Redis container's data if you later configure persistent volumes, review the relevant volume configuration before removing it.

## Build and run without Docker

For Java development, the Maven Wrapper can build and test the application without requiring a globally installed Maven distribution.

On Windows, use the Maven Wrapper command script if it is present:

```powershell
.\mvnw.cmd clean verify
```

To start the Spring Boot application:

```powershell
.\mvnw.cmd spring-boot:run
```

A reachable Redis instance and appropriate application configuration are required when running outside Docker Compose. See the [Configuration Guide](configuration.md) for the application settings.

## Troubleshooting

**Docker cannot connect to the daemon**

Make sure Docker Desktop or the Docker Engine is running.

**Gateway containers fail to start**

Inspect the logs:

```powershell
docker compose logs gateway-1 gateway-2 gateway-3
```

Check that Redis is healthy:

```powershell
docker compose ps redis
```

**Redis connection errors**

When running inside Docker Compose, the gateways connect to Redis using the service hostname `redis`, not `localhost`.

**Port already in use**

Check whether another application is using ports `8081`, `8082`, `8083`, `6379`, `9090`, `3000`, or `16686`.

**Docker image not found**

Build the application image before starting Compose:

```powershell
docker build -t distributed-traffic-control:latest .
```

## Next steps

- [Quick Start](quick-start.md) — make your first traffic-control request.
- [Configuration](configuration.md) — understand application and environment settings.
- [Architecture Overview](../architecture/overview.md) — understand the distributed system design.