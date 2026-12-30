# Architecture Overview

Distributed Traffic Control v2.0.0 is a modular Java library for Spring Boot applications. A consumer adds a starter dependency and uses the configured core API inside its own application.

The library supports local in-memory implementations and Redis-backed coordination. It does not require the consumer to deploy the repository's former standalone gateway application.

## 1. High-level architecture

```mermaid
flowchart TB
    App[Consumer Spring Boot Application]
    Starter[Spring Boot Starter]
    Auto[Auto-Configuration]
    Core[Traffic Control Core]
    Local[Local Implementations]
    RedisAuto[Redis Auto-Configuration]
    RedisModule[Redis Module]
    Redis[(Redis)]

    App --> Starter
    Starter --> Auto
    Auto --> Core
    Core --> Local
    Starter -. Redis starter adds .-> RedisAuto
    RedisAuto --> RedisModule
    RedisModule --> Redis
```

The base starter configures local implementations. The Redis starter adds Redis-backed policy storage and distributed lease coordination. The optional web starter adds Spring MVC integration; it does not turn the library into a reverse proxy or independently deployed API gateway.

## 2. Module responsibilities

| Module | Responsibility |
|---|---|
| `distributed-traffic-control-core` | Framework-independent request, decision, policy, and service abstractions |
| `distributed-traffic-control-redis` | Redis-backed policy and coordination implementations |
| `distributed-traffic-control-spring-boot-autoconfigure` | Base Spring Boot bean configuration and properties |
| `distributed-traffic-control-spring-boot-autoconfigure-redis` | Redis-specific auto-configuration |
| `distributed-traffic-control-spring-boot-starter` | Dependency entry point for local integration |
| `distributed-traffic-control-spring-boot-starter-redis` | Dependency entry point for Redis-backed integration |
| `distributed-traffic-control-spring-boot-starter-web` | Optional MVC integration |
| `distributed-traffic-control-legacy` | Retained legacy application module |

## 3. Consumer integration boundary

The consumer application owns its HTTP endpoints, authentication, request lifecycle, deployment, and operational infrastructure.

The library provides the core traffic-control service and configured implementations. A typical application injects `TrafficControlService`, constructs a `TrafficRequest`, and evaluates it. Policy registration and lookup are handled through `PolicyStore`.

## 4. Local and Redis-backed modes

### Local mode

The base starter uses in-memory implementations. State belongs to the application process, so separate application instances do not automatically share policy or coordination state.

### Redis-backed mode

The Redis starter configures Redis-backed policy storage and distributed lease coordination. Participating instances connect to the same Redis deployment and should use distinct allocation node IDs.

Redis provides shared coordination state; infrastructure availability, replication, persistence, and high availability remain responsibilities of the consumer's deployment.

## 5. Request evaluation and coordination

The core service evaluates a request against the applicable policy and returns a `TrafficDecision`. Depending on the selected implementation and policy type, quota operations may use local state or Redis-backed coordination.

Lease allocation allows an instance to consume its allocated capacity locally rather than requiring every request to acquire a new allocation. Lease expiry and ownership checks support recovery of unused capacity.

## 6. Configuration and extension

The starter configures default implementations and backs off when matching application beans are supplied. Consumer applications can provide their own beans where the supported abstractions allow customization.

The principal configuration areas are allocation identity and lease settings, plus Redis connection and namespace settings when using the Redis starter.

## 7. Observability and operations

The library includes Micrometer instrumentation in relevant modules. Exporters, dashboards, tracing infrastructure, health endpoints, and alerting are configured by the consumer application.

Explicit lease release is available through the allocator API. The consumer remains responsible for invoking lifecycle operations such as `releaseAll()` when it requires prompt release during shutdown.

## Related documentation

- [Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Failure Handling](failure-handling.md)
- [Installation](../getting-started/installation.md)
- [Configuration](../getting-started/configuration.md)
