# Quick Start

This guide shows how to run the Spring Boot consumer example and make your first traffic-control evaluation using the v2 library.

The example is an ordinary Spring Boot application that integrates the library in-process through dependency injection. It does not call a separate traffic-control gateway.

## 1. Prerequisites

- JDK 21
- Docker and Docker Compose
- The repository's Maven Wrapper

## 2. Install the library locally

From the repository root, build and install the Maven modules:

**Windows PowerShell**

```powershell
.\mvnw.cmd clean install
```

**Linux or macOS**

```bash
./mvnw clean install
```

This makes the v2.0.0 artifacts available to the example consumer through your local Maven repository. Public Maven repository availability has not been confirmed.

## 3. Start Redis

The consumer example uses the Redis-backed starter. Start the Redis service from the repository root:

```powershell
docker compose up -d redis
```

Verify that Redis is running:

```powershell
docker compose ps redis
```

The consumer's Redis connection is configured in its `application.properties`:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

## 4. Run the Spring Boot consumer

Start the example application from the repository root:

```powershell
.\mvnw.cmd -f .\examples\spring-boot-autoconfiguration-consumer\pom.xml spring-boot:run
```

The consumer listens on port `8092`.

This example demonstrates the library's Spring Boot auto-configuration: the consumer includes the Redis starter and injects `TrafficControlService` rather than manually constructing the internal traffic-control components.

## 5. Evaluate a request

Send a request to the consumer's traffic-check endpoint:

```powershell
Invoke-RestMethod `
  -Uri "http://localhost:8092/api/traffic/check" `
  -Method POST `
  -Headers @{"X-User-Id" = "user-123"}
```

The example endpoint obtains the user identifier from the `X-User-Id` header and delegates evaluation to the injected traffic-control service.

The response includes the traffic decision. A decision can be `ALLOWED` or `REJECTED`; both are valid evaluation outcomes. A rejection means the library evaluated the request and denied it according to the active policy, not necessarily that the HTTP request to the consumer failed.

## 6. Explore the consumer example

The complete runnable example is in:

`examples/spring-boot-autoconfiguration-consumer`

Its [README](../../examples/spring-boot-autoconfiguration-consumer/README.md) documents the consumer setup, endpoint, and auto-configuration flow.

## 7. Stop the example

Stop the Spring Boot application with `Ctrl+C`, then stop Redis:

```powershell
docker compose down
```

## Where to go next

- [Installation](installation.md) — choose and add a starter to your own application.
- [Configuration](configuration.md) — configure Redis and traffic-control behavior.
- [Architecture Overview](../architecture/overview.md) — understand the library modules and integration design.
- [Distributed Coordination](../architecture/distributed-coordination.md) — learn how instances coordinate shared capacity.
