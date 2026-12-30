# Architecture Components

This page explains the responsibilities and boundaries of the v2.0.0 modules. Distributed Traffic Control is designed as a library that an existing Spring Boot application can integrate; it is not required to run as a separate gateway service.

## 1. Module overview

The repository separates the public traffic-control API, coordination implementations, Spring Boot wiring, and consumer-facing dependency artifacts.

| Module | Responsibility |
|---|---|
| `distributed-traffic-control-core` | Framework-independent domain types, service contracts, policy abstractions, quota algorithms, and in-memory implementations |
| `distributed-traffic-control-redis` | Redis-backed lease coordination, distributed token-bucket operations, Redis policy storage, and policy-change messaging |
| `distributed-traffic-control-spring-boot-autoconfigure` | Spring Boot bean configuration for the core/local implementation |
| `distributed-traffic-control-spring-boot-autoconfigure-redis` | Spring Boot configuration for Redis-backed components and Redis-specific properties |
| `distributed-traffic-control-spring-boot-starter` | Consumer dependency that brings in the base auto-configuration |
| `distributed-traffic-control-spring-boot-starter-redis` | Consumer dependency that adds Redis-backed auto-configuration to the base starter |
| `distributed-traffic-control-spring-boot-starter-web` | Optional web integration dependency for applications using Spring MVC |
| `distributed-traffic-control-legacy` | Retained legacy application module; it is separate from the modular library integration path |

The starter artifacts are dependency entry points. The actual domain and coordination behavior lives in the core and Redis modules, while the auto-configuration modules assemble those implementations as Spring beans.

## 2. High-level architecture

The following diagram shows the main library layers and the optional Redis integration.

```mermaid
flowchart TD
    Consumer[Existing Spring Boot application]
    Starter[Spring Boot Starter]
    AutoConfig[Core Auto-configuration]
    Service[TrafficControlService]
    Provider[PolicyProvider / PolicyStore]
    Quota[QuotaCoordinator and algorithms]
    Allocator[CapacityAllocator]
    Core[Core module and local implementations]

    RedisStarter[Redis Starter]
    RedisAuto[Redis Auto-configuration]
    RedisImpl[Redis module implementations]
    Redis[(Redis)]

    Consumer --> Starter
    Starter --> AutoConfig
    AutoConfig --> Service
    AutoConfig --> Core
    Service --> Provider
    Service --> Quota
    Service --> Allocator

    Consumer -. optional Redis dependency .-> RedisStarter
    RedisStarter --> RedisAuto
    RedisAuto --> RedisImpl
    RedisImpl --> Redis
    RedisAuto -. configures Redis-backed beans .-> Provider
    RedisAuto -. configures Redis-backed coordination .-> Allocator
```

The application normally interacts with the library through `TrafficControlService` and policy-management abstractions. It does not need to construct internal coordinators or call Redis scripts directly.

## 3. Core domain and service API

**Module:** `distributed-traffic-control-core`

The core module contains the domain model and contracts used by consumers and infrastructure implementations. It does not require Spring Boot or Redis to define the traffic-control API.

### TrafficControlService

The primary evaluation contract is:

```java
TrafficDecision evaluate(TrafficRequest request);
```

A consumer can inject this interface and submit a `TrafficRequest`. The result is a `TrafficDecision` with an `ALLOWED` or `REJECTED` status, a reason, and remaining-capacity information.

### Request and subject model

A request identifies the operation being evaluated, the subject making it, the resource, and the request timestamp. `TrafficSubject` represents a subject such as a user, API key, IP address, or tenant.

### Policy model

`TrafficPolicy` describes the policy ID, name, algorithm type, status, capacity, refill rate, optional window duration, creation time, and version.

Supported policy types are:

| Type | Purpose |
|---|---|
| `TOKEN_BUCKET` | Controls consumption using a replenishing token balance |
| `FIXED_WINDOW` | Applies a quota within fixed time windows |
| `SLIDING_WINDOW` | Evaluates usage over a moving time window |

Policies can be `ACTIVE` or `INACTIVE`.

## 4. Policy abstractions and storage

**Package:** `policy`

The policy layer separates policy lookup from the underlying storage mechanism.

- `PolicyProvider` supplies policies to the traffic evaluation path.
- `PolicyStore` defines policy registration, lookup, update, removal, and default-policy operations.
- `InMemoryPolicyProvider` provides a local in-memory implementation and implements both `PolicyProvider` and `PolicyStore`.
- `RedisPolicyStore`, in the Redis module, implements both interfaces using Redis.

This abstraction allows the core evaluation flow to work with a policy provider without depending directly on Redis.

### Redis policy storage

`RedisPolicyStore` stores policy values in Redis and maintains a process-local cache with a 30-second time-to-live. It supports resource policies, subject/resource policies, hierarchical scopes, and a default policy.

The Redis auto-configuration also wires policy-change publishing and subscription. A received change notification clears the subscriber instance's local policy cache. Redis Pub/Sub is transient; it is not a durable change log.

Policy management is performed through the `PolicyStore` abstraction. Applications can register and update policies in their own startup or administration workflows.

## 5. Quota coordination and algorithms

**Package:** `quota`

`QuotaCoordinator` defines quota consumption for a quota key and policy. The core module provides `InMemoryQuotaCoordinator`, which stores quota state in process-local memory and delegates algorithm execution through a `TrafficControlAlgorithmResolver`.

The in-memory resolver maps policy types to the corresponding algorithm implementations:

- `TokenBucketTrafficControlAlgorithm`
- `FixedWindowTrafficControlAlgorithm`
- `SlidingWindowTrafficControlAlgorithm`

The local quota coordinator is process-local. Its state is not shared between application replicas.

The Redis module separately provides a distributed token-bucket implementation through the `DistributedTokenBucket` abstraction. In the Redis auto-configuration, `RedisLeaseCoordinator` supplies this implementation. Do not assume that the in-memory fixed-window and sliding-window quota implementations become distributed merely because Redis is also enabled.

## 6. Capacity allocation and leases

**Packages:** `allocation` and `lease`

Capacity allocation manages leases that reserve portions of a global capacity pool.

### CapacityAllocator

`CapacityAllocator` coordinates lease allocation, consumption, and release for the local application instance. `InMemoryCapacityAllocator` is the provided implementation. It uses an `AllocationStrategy` to determine requested lease capacity and a `LeaseStore` to track leases known by that process.

### LeaseCoordinator

`LeaseCoordinator` defines operations for acquiring, consuming, renewing, releasing, and recovering leases.

The core module provides `InMemoryLeaseCoordinator`. The Redis module provides `RedisLeaseCoordinator`, which implements `LeaseCoordinator` and `DistributedTokenBucket`.

Redis lease operations use Lua scripts to perform related state changes atomically. Lease state stored in Redis is distinct from the allocator's local `LeaseStore`, which tracks leases used by that application instance.

### Lease lifecycle

A lease includes its owner, allocated and remaining capacity, issue time, and expiry. Expired lease capacity can be reclaimed by the coordinator. The Redis implementation uses Redis server time for lease timing and Lua scripts for atomic coordination.

## 7. Redis integration

**Module:** `distributed-traffic-control-redis`

The Redis module contains infrastructure implementations rather than the public consumer entry point. Its main responsibilities include:

- Distributed lease coordination through `RedisLeaseCoordinator`.
- Distributed token-bucket consumption through the same coordinator.
- Policy persistence through `RedisPolicyStore`.
- Policy-change publication and subscription for cache invalidation.
- Redis key construction through `RedisKeyBuilder`.

The Redis implementations use Spring Data Redis, including `StringRedisTemplate`. The Redis auto-configuration expects the consuming application to provide a working Spring Boot Redis connection configuration.

Redis-backed state can be shared by application instances connected to the same Redis deployment. Redis itself still needs an appropriate availability, persistence, and recovery design; the library does not provide Redis high availability.

## 8. Spring Boot auto-configuration

**Modules:**
- `distributed-traffic-control-spring-boot-autoconfigure`
- `distributed-traffic-control-spring-boot-autoconfigure-redis`

The base auto-configuration creates core beans when the application has not supplied matching beans. These include a clock, local lease and quota coordinators, policy provider, algorithm resolver, capacity allocator, and `TrafficControlService`.

The Redis auto-configuration registers Redis-specific properties and Redis-backed beans when the required Redis classes are available. It provides Redis lease coordination, Redis policy storage, policy-change messaging, and the Redis key builder.

Auto-configuration uses conditional bean creation so an application can provide its own implementation for supported abstractions.

### Configuration responsibilities

The base allocation properties include:

```properties
allocation.node-id=local-node
allocation.lease-duration=30s
allocation.lease-capacity=10
```

Redis-specific properties include:

```properties
traffic-control.redis.key-namespace=traffic-control
traffic-control.failure-handling.redis-strategy=FAIL_CLOSED
```

Spring Boot's Redis connection properties, such as `spring.data.redis.host` and `spring.data.redis.port`, configure the Redis connection itself; they are not custom traffic-control properties.

The `redis-strategy` property currently binds the declared `FAIL_OPEN` and `FAIL_CLOSED` values, with `FAIL_CLOSED` as the default. The current Redis runtime path does not yet apply this property as an automatic fallback for Redis operation exceptions. See [Failure Handling](failure-handling.md).

## 9. Starter artifacts

The starter modules provide convenient dependency choices for consumer applications.

| Starter | Use it when |
|---|---|
| `distributed-traffic-control-spring-boot-starter` | You want the base Spring Boot integration with local in-memory implementations |
| `distributed-traffic-control-spring-boot-starter-redis` | You want the base integration plus Redis-backed policy and coordination components |
| `distributed-traffic-control-spring-boot-starter-web` | Your application also needs the optional Spring MVC integration dependency |

The Redis starter builds on the base starter and adds Redis auto-configuration. The web starter adds Spring MVC support; it does not turn the library into a standalone reverse proxy or API gateway.

For dependency installation and setup, see [Installation](../getting-started/installation.md) and [Quick Start](../getting-started/quick-start.md).

## 10. Consumer application boundary

The consuming application owns its HTTP controllers, authentication, request identity extraction, API response mapping, and deployment topology. The library exposes the traffic-control service and supporting abstractions; an application can call that service from an existing request handler or other application workflow.

The repository includes a Spring Boot consumer example that demonstrates in-process integration. Its example HTTP endpoint belongs to that example application and should not be treated as a mandatory endpoint supplied by every library consumer.

## 11. Key design boundaries

Keep these boundaries in mind when integrating or extending the library:

- The core module defines domain contracts and local implementations without requiring Redis.
- Redis-backed coordination and policy storage live in the Redis module.
- Spring Boot auto-configuration assembles implementations; starter artifacts simplify dependency selection.
- In-memory state is local to one process.
- Redis-backed lease and token-bucket operations share state through Redis, subject to the Redis deployment's guarantees.
- The in-memory fixed-window and sliding-window quota algorithms are not automatically distributed.
- The consuming application controls its HTTP behavior and operational deployment.

## Related documentation

- [Architecture Overview](overview.md)
- [Distributed Coordination](distributed-coordination.md)
- [Failure Handling](failure-handling.md)
- [Installation](../getting-started/installation.md)
- [Configuration](../getting-started/configuration.md)
- [Quick Start](../getting-started/quick-start.md)
