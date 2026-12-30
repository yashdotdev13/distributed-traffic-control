# Distributed Traffic Control

**A reusable traffic-control library for Spring Boot applications.**

Distributed Traffic Control provides traffic-policy evaluation and quota coordination that an existing Spring Boot application can integrate through Maven starter dependencies. It is not necessary to deploy a separate gateway application or copy the project's internal implementation into a consumer service.

## What it provides

- A framework-independent core API for evaluating traffic requests.
- Local in-memory implementations for single-instance use.
- Redis-backed policy storage and distributed lease coordination for multi-instance applications.
- Spring Boot auto-configuration and starter artifacts.
- Optional Spring MVC integration through a separate web starter.

## Choose an integration

| Requirement | Starter |
|---|---|
| Local in-memory traffic control | `distributed-traffic-control-spring-boot-starter` |
| Redis-backed shared coordination | `distributed-traffic-control-spring-boot-starter-redis` |
| Spring MVC integration | `distributed-traffic-control-spring-boot-starter-web` |

The Redis starter builds on the base starter. Choose the web starter only when the application needs the optional MVC integration.

## Architecture at a glance

```text
Consumer Spring Boot Application
              |
       Starter dependency
              |
   Auto-configured core API
              |
     TrafficControlService
              |
     +--------+--------+
     |                 |
 Local implementations  Redis implementations
     |                 |
 In-process state      Shared Redis state
```

With local implementations, state is held within the application process. With the Redis starter, supported policy and lease coordination state is shared through Redis.

See the [Architecture Overview](architecture/overview.md) for module responsibilities and integration boundaries.

## Technology

| Area | Technologies |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.1.1 |
| Core | Java |
| Redis integration | Spring Data Redis |
| Metrics and instrumentation | Micrometer |
| Testing | JUnit, Mockito, Testcontainers |
| Build | Maven |

## Getting started

1. Build and install the project artifacts locally with `.\mvnw.cmd clean install` on Windows, or `./mvnw clean install` on macOS/Linux.
2. Add the starter that matches the application's coordination requirements.
3. Configure Redis connection properties if using the Redis starter.
4. Inject `TrafficControlService` and evaluate a `TrafficRequest`.
5. Register and manage policies through the configured `PolicyStore`.

Start with the [Installation Guide](getting-started/installation.md), then follow the [Quick Start](getting-started/quick-start.md).

**Artifact availability:** The v2.0.0 coordinates are defined by the project, but publication to a public Maven repository has not been confirmed. Use the local Maven installation workflow until publication is verified.

## Examples

- [Spring Boot Auto-Configuration Consumer](https://github.com/yashdotdev13/distributed-traffic-control/tree/feature/v2.0.0/documentation-release/examples/spring-boot-autoconfiguration-consumer/README.md) demonstrates in-process library integration.
- [Spring Boot REST Client](https://github.com/yashdotdev13/distributed-traffic-control/tree/feature/v2.0.0/documentation-release/examples/spring-boot-client/README.md) is an HTTP client example. Its endpoint belongs to the example application, not a general REST API contract for the library.

## Documentation

- **Getting Started:** installation, quick start, and configuration.
- **Architecture:** core modules, distributed coordination, lease lifecycle, and failure handling.
- **Guides:** local development, deployment, monitoring, and troubleshooting.
- **Operations:** Redis operations, graceful shutdown, and production checklist.
- **Reference:** public core API and configuration properties.
- **Project Design:** earlier product requirements and system-design material; these pages describe design intent and may include concepts not implemented in v2.0.0.
- **Benchmarks and Articles:** historical engineering material. Treat measured results and older gateway-based examples as historical, not as current library guarantees.

## Contributing

See the [Contributing Guide](contributing.md) for development setup and contribution workflow.

## License

Distributed Traffic Control is licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
