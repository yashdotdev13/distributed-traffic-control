# Spring Boot Auto-Configuration Consumer

A standalone Spring Boot application demonstrating how an application integrates with Distributed Traffic Control using the library's Spring Boot auto-configuration.

Unlike the REST client example, this application uses `TrafficControlService` directly through dependency injection. No HTTP call to a separate traffic-control gateway is required.

## Architecture

```text
Spring Boot Consumer (Port 8092)
          |
          v
   TrafficController
          |
          v
   TrafficControlService
          |
          v
 Traffic Decision Engine
          |
          v
         Redis
```

## Prerequisites

- Java 21
- Maven 3.9+ (or the project's Maven wrapper)
- Docker and Docker Compose
- Redis running locally

## 1. Build and Install the Library

From the repository root:

```powershell
.\mvnw.cmd clean install -DskipTests
```

This installs the Distributed Traffic Control library into your local Maven repository so the consumer can use it as a dependency.

## 2. Start Redis

From the repository root:

```powershell
docker compose up -d redis
```

Verify Redis is healthy:

```powershell
docker compose ps redis
```

## 3. Configure the Consumer

The application listens on port `8092`.

Its default configuration is available in:

```text
src/main/resources/application.properties
```

Redis connection settings:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

## 4. Run the Consumer

From the repository root:

```powershell
.\mvnw.cmd -f .\examples\spring-boot-autoconfiguration-consumer\pom.xml spring-boot:run
```

The consumer starts at:

```text
http://localhost:8092
```

## 5. Send a Request

Evaluate a traffic-control request:

```powershell
Invoke-RestMethod `
  -Uri "http://localhost:8092/api/traffic/check" `
  -Method POST `
  -Headers @{"X-User-Id" = "user-123"}
```

Example response:

```text
status            : ALLOWED
reason            : Request allowed
remainingCapacity : 99
allowed           : True
```

## 6. How Auto-Configuration Works

The consumer declares the Distributed Traffic Control library as a Maven dependency.

Spring Boot discovers the library's auto-configuration through:

```text
META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

The library automatically configures the required traffic-control components, including:

- `TrafficControlService`
- `TrafficDecisionEngine`
- `PolicyManagementService`
- Redis infrastructure
- Traffic-control algorithms

The consumer injects `TrafficControlService` through constructor injection.

No manual `@Import` or explicit configuration of the library's internal beans is required.

## 7. Stop the Environment

Stop the consumer using `Ctrl+C`.

Stop Redis:

```powershell
docker compose down
```

## Scope

This example demonstrates in-process Spring Boot auto-configuration and direct integration with the Distributed Traffic Control library.

It is intentionally separate from the REST client example, which demonstrates integration through HTTP.

The example focuses on traffic evaluation and does not implement a complete business workflow.