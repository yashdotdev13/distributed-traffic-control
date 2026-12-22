# Spring Boot Traffic Control Client

A standalone Spring Boot application demonstrating how an existing application integrates with the Distributed Traffic Control service over HTTP.

This example uses the Traffic Control REST API directly. It does not require a Spring Boot Starter or any dependency on the main application's internal implementation.

## Architecture

```text
Spring Boot Consumer (Port 8091)
          |
          v
   OrderController
          |
          v
  TrafficDecisionService
          |
          v
   TrafficControlClient
          |
          | HTTP POST
          v
Distributed Traffic Control (Port 8081)
          |
          v
         Redis
```

## Prerequisites

- Java 21
- Maven 3.9+ (or the project's Maven wrapper)
- Docker and Docker Compose
- Distributed Traffic Control service running locally

## 1. Start Distributed Traffic Control

From the repository root:

```powershell
docker build -t distributed-traffic-control:latest .
docker compose up -d
```

Verify the gateway is healthy:

```powershell
docker compose ps
```

The example uses gateway 1 at:

```text
http://localhost:8081
```

## 2. Configure the Consumer

The application listens on port `8091`.

Set the Traffic Control service URL:

```powershell
$env:TRAFFIC_CONTROL_URL = "http://localhost:8081"
```

The default configuration is available in `src/main/resources/application.yml`.

You can override the service URL using the `TRAFFIC_CONTROL_URL` environment variable.

## 3. Run the Consumer

From the repository root:

```powershell
mvn -f examples/spring-boot-client/pom.xml spring-boot:run
```

The consumer starts at:

```text
http://localhost:8091
```

## 4. Send a Request

Send an order request:

```powershell
Invoke-RestMethod `
  -Uri "http://localhost:8091/api/orders" `
  -Method POST `
  -Headers @{"X-User-Id" = "user-123"}
```

When the traffic-control service allows the request, the consumer proceeds with its simulated order operation.

## 5. Decision Handling

The consumer handles traffic-control decisions as follows:

| Decision / Failure | Consumer behavior |
|---|---|
| ALLOWED | Continues the order operation |
| REJECTED | Returns HTTP 429 |
| Connection failure | Returns HTTP 503 |
| Other REST client failure | Returns HTTP 502 |

The example demonstrates how an application can enforce a distributed traffic-control decision before executing its business operation.

**Note:** The order operation is simulated. This example does not implement order persistence or a complete e-commerce workflow.

## 6. Run Tests

From the repository root:

```powershell
mvn -f examples/spring-boot-client/pom.xml clean verify
```

The tests cover the REST client integration and traffic decision service behavior.

## Run Tests

From the repository root:

```powershell
.\mvnw.cmd -f .\examples\spring-boot-autoconfiguration-consumer\pom.xml test

## 7. Stop the Environment

Stop the consumer using `Ctrl+C`.

Stop the infrastructure from the repository root:

```powershell
docker compose down
```

## Scope

This is an integration example demonstrating the standalone REST API.

It is intentionally separate from the main application. A dedicated Spring Boot Starter can be introduced later once the integration contract is stable.
