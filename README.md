<div align="center">

# Distributed Traffic Control

### A reusable traffic-control library for Spring Boot applications

<p>
  Add traffic policies to an existing application and evaluate requests through a simple Java API.
  Choose local in-memory coordination for a single instance or Redis-backed coordination across instances.
</p>

<p>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control/actions/workflows/ci.yml">
    <img src="https://github.com/yashdotdev13/distributed-traffic-control/actions/workflows/ci.yml/badge.svg" alt="CI">
  </a>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control">
    <img src="https://img.shields.io/github/stars/yashdotdev13/distributed-traffic-control?style=flat-square&logo=github&label=Stars" alt="GitHub Stars">
  </a>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control/issues">
    <img src="https://img.shields.io/github/issues/yashdotdev13/distributed-traffic-control?style=flat-square&logo=github&label=Open%20Issues" alt="Open Issues">
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Java-21-orange?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white" alt="Redis">
  <img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=flat-square" alt="Apache 2.0">
</p>

[Getting Started](#getting-started) · [Modules](#modules) · [How It Works](#how-it-works) · [Documentation](#documentation) · [Contributing](#contributing)

</div>

---

## Overview

Distributed Traffic Control is a modular Java library that helps applications enforce traffic policies across one or more application instances.

A per-instance in-memory counter cannot, by itself, enforce a shared global limit. If several instances each accept traffic independently, their combined accepted traffic can exceed the intended limit.

This project provides a reusable traffic-control core and Spring Boot integration. An application creates a `TrafficRequest`, passes it to `TrafficControlService`, and receives a `TrafficDecision`. The application remains responsible for enforcing that decision—for example, by allowing or rejecting an incoming HTTP request.

**The project is a library, not a reverse proxy or a standalone API gateway.** You integrate it into your existing application; you do not need to replace your application with this repository's example service.

## Why use it?

- **Integrate into an existing Spring Boot application:** use a starter and inject `TrafficControlService`.
- **Choose a coordination model:** use in-memory implementations locally or Redis-backed implementations for shared coordination.
- **Use multiple traffic algorithms:** Token Bucket, Fixed Window, and Sliding Window.
- **Define policies:** model capacity, refill rate, algorithm type, status, and optional window duration.
- **Customize components:** Spring Boot auto-configuration backs off when an application supplies its own matching beans.
- **Keep the application in control:** the library returns a decision; your application decides how to map it to its own HTTP or business behavior.

## Getting Started

### Requirements

- Java 21 or later
- Spring Boot 4.1.1
- Redis 7 or compatible Redis service when using the Redis starter

### Choose a starter

| Use case | Maven artifact |
|---|---|
| Local in-memory integration | `distributed-traffic-control-spring-boot-starter` |
| Redis-backed integration | `distributed-traffic-control-spring-boot-starter-redis` |
| Spring MVC application integration | `distributed-traffic-control-spring-boot-starter-web` |

The Redis starter includes the base starter. The Web starter includes the base starter and Spring MVC.

> **Artifact availability:** version `2.0.0` is defined by this repository's Maven build. Public repository publication is not confirmed yet. Until the artifacts are published to a Maven repository available to your application, build and install the project locally before adding these coordinates as dependencies.

For local installation, clone the repository and run the Maven reactor from its root:

```bash
git clone https://github.com/yashdotdev13/distributed-traffic-control.git
cd distributed-traffic-control
./mvnw clean install
```

On Windows PowerShell:

```powershell
.\mvnw.cmd clean install
```

Then add the starter you need to your Spring Boot application's `pom.xml`. For a Redis-backed application:

```xml
<dependency>
    <groupId>io.github.yashdotdev13</groupId>
    <artifactId>distributed-traffic-control-spring-boot-starter-redis</artifactId>
    <version>2.0.0</version>
</dependency>
```

For an in-memory integration, use `distributed-traffic-control-spring-boot-starter` instead.

### Configure Redis integration

The Redis starter uses the Spring Boot Redis connection configuration. For a local Redis instance:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379

allocation.node-id=orders-service-1
allocation.lease-duration=30s
allocation.lease-capacity=10

traffic-control.redis.key-namespace=orders-service
traffic-control.failure-handling.redis-strategy=FAIL_CLOSED
```

The `allocation` properties configure the node identity, lease duration, and lease capacity. The Redis namespace separates this library's keys from other applications sharing the Redis deployment. The Redis failure strategy defaults to `FAIL_CLOSED`.

### Use the service

Inject `TrafficControlService` into an application component and evaluate a request:

```java
TrafficRequest request = new TrafficRequest(
        UUID.randomUUID().toString(),
        new TrafficSubject("user-123", TrafficSubjectType.USER),
        "/api/orders",
        Instant.now()
);

TrafficDecision decision = trafficControlService.evaluate(request);

if (decision.isAllowed()) {
    // Continue application processing.
} else {
    // Apply the application's rejection behavior.
}
```

The service evaluates a request against the configured policy provider and quota coordination components. Register policies through the `PolicyStore` API. See the [Quick Start](docs/getting-started/quick-start.md) for a complete Spring Boot example and policy setup.

### Example Application

Want to see the library integrated into a real Spring Boot application?

Check out the **[Distributed Traffic Control Demo](https://github.com/yashdotdev13/distributed-traffic-control-demo)** — a minimal consumer application demonstrating how to integrate the library using the Spring Boot starter.

The demo covers:

- Adding the library dependency through Maven.
- Injecting `TrafficControlService` using Spring Boot auto-configuration.
- Registering a traffic policy.
- Applying token-bucket rate limiting to an API.
- Verifying request limits and user-level isolation.
- Observing token refill over time.

**Explore the complete implementation:** [distributed-traffic-control-demo](https://github.com/yashdotdev13/distributed-traffic-control-demo)

## Modules

The v2 project is split into modules so applications can depend on the integration level they need.

| Module | Responsibility |
|---|---|
| `distributed-traffic-control-core` | Framework-independent traffic models, policies, algorithms, and core contracts |
| `distributed-traffic-control-redis` | Redis-backed coordination and policy storage |
| `distributed-traffic-control-spring-boot-autoconfigure` | Default in-memory Spring Boot bean configuration and allocation properties |
| `distributed-traffic-control-spring-boot-autoconfigure-redis` | Redis-specific Spring Boot auto-configuration and properties |
| `distributed-traffic-control-spring-boot-starter` | Starter for the core Spring Boot integration |
| `distributed-traffic-control-spring-boot-starter-redis` | Starter for Redis-backed Spring Boot integration |
| `distributed-traffic-control-spring-boot-starter-web` | Starter that adds Spring MVC to the base integration |
| `distributed-traffic-control-legacy` | Legacy application module retained in the repository |

Choose the base starter for local in-memory coordination. Choose the Redis starter when multiple application instances need shared Redis-backed coordination. The Web starter adds Spring MVC; it does not turn the library into a reverse proxy.

## How It Works

At a high level, the application submits a request to the traffic-control service. The service resolves the applicable policy and delegates quota evaluation and capacity coordination to the configured components.

```mermaid
flowchart TD
    A[Existing application] --> B[TrafficControlService]
    B --> C[PolicyProvider]
    B --> D[QuotaCoordinator]
    D --> E[Traffic-control algorithm]
    D --> F[CapacityAllocator]
    F --> G{Coordination implementation}
    G --> H[In-memory]
    G --> I[Redis-backed]
    B --> J[TrafficDecision]
    J --> K[Application enforces decision]
```

Available policy algorithm types:

- `TOKEN_BUCKET`
- `FIXED_WINDOW`
- `SLIDING_WINDOW`

With the base starter, auto-configuration supplies in-memory implementations by default. With the Redis starter and a configured Redis connection, Redis-specific auto-configuration supplies Redis-backed coordination and policy storage.

## Configuration Reference

| Property | Default | Purpose |
|---|---|---|
| `allocation.node-id` | `local-node` | Identifier for the application node |
| `allocation.lease-duration` | `30s` | Duration of an allocated lease |
| `allocation.lease-capacity` | `10` | Capacity allocated per lease |
| `traffic-control.redis.key-namespace` | `traffic-control` | Namespace used to build Redis keys |
| `traffic-control.failure-handling.redis-strategy` | `FAIL_CLOSED` | Redis failure strategy |

Redis-specific properties are relevant when using the Redis integration. See the [Configuration Guide](docs/getting-started/configuration.md) and [Configuration Reference](docs/reference/configuration-reference.md) for details.

## Documentation

Start with the integration guides:

| Guide | Description |
|---|---|
| [Installation](docs/getting-started/installation.md) | Add the appropriate starter to an application |
| [Quick Start](docs/getting-started/quick-start.md) | Configure policies and evaluate a request |
| [Configuration](docs/getting-started/configuration.md) | Configure local and Redis-backed integration |

Additional documentation:

- [Architecture overview](docs/architecture/overview.md)
- [Components](docs/architecture/components.md)
- [Distributed coordination](docs/architecture/distributed-coordination.md)
- [Lease lifecycle](docs/architecture/lease-lifecycle.md)
- [Failure handling](docs/architecture/failure-handling.md)
- [Redis operations](docs/operations/redis-operations.md)
- [Troubleshooting](docs/guides/troubleshooting.md)
- [API reference](docs/reference/api.md)
- [Contributing guide](docs/contributing.md)

The documentation website is available at [GitHub Pages](https://yashdotdev13.github.io/distributed-traffic-control/) when the documentation workflow has successfully published it.

## Development and Validation

Build and run the repository's Maven verification from the root:

```bash
./mvnw -B verify
```

On Windows PowerShell:

```powershell
.mvnw.cmd -B verify
```

The repository includes unit and integration tests for core behavior and Redis-backed coordination. Redis integration tests require a reachable Redis service or the test infrastructure configured by the project.

The repository also retains a legacy application, deployment material, and operational validation documentation. Those resources are useful for understanding the earlier application implementation, but the v2 integration path is the modular starter-based approach described above.

## Contributing

Contributions, bug reports, and suggestions are welcome.

1. Read the [Contributing Guide](docs/contributing.md).
2. Check the [open issues](https://github.com/yashdotdev13/distributed-traffic-control/issues).
3. Open an issue to discuss substantial changes before implementation.
4. Submit a pull request with a clear description and relevant tests.

## Author

**Yash Chauhan** · [GitHub](https://github.com/yashdotdev13)

## License

Distributed Traffic Control is licensed under the [Apache License 2.0](LICENSE).
