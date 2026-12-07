# Architecture Overview

Distributed Traffic Control is a Spring Boot-based distributed traffic-control system that coordinates request decisions across multiple gateway instances using Redis.

The system combines traffic policies, quota evaluation, distributed capacity allocation, and lease coordination to make traffic decisions while allowing multiple application instances to operate against shared coordination state.

This page describes the high-level architecture, the responsibilities of its main components, and the request-processing flow.

## 1. High-level architecture

The application can run as multiple gateway instances behind a load balancer. Each instance exposes the traffic evaluation API and participates in distributed coordination through Redis.

The main infrastructure components are:

- **Gateway instances:** Receive and process traffic evaluation requests.
- **Redis:** Stores shared policy and coordination state, including global capacity, leases, and token-bucket state.
- **Prometheus:** Collects application metrics.
- **Grafana:** Provides metrics dashboards.
- **Jaeger:** Receives and displays distributed traces through OpenTelemetry.

### Architecture diagram

```mermaid
flowchart TB
    Client[Client Applications]
    LB[Load Balancer]

    subgraph Gateways["Spring Boot Gateway Instances"]
        G1[Gateway 1]
        G2[Gateway 2]
        G3[Gateway 3]

        subgraph Processing["Request Processing"]
            API[Traffic Controller]
            Service[Traffic Control Service]
            Engine[Traffic Decision Engine]
            Allocator[Capacity Allocator]
            Coordinator[Lease Coordinator]
        end
    end

    Redis[(Redis)]

    subgraph Observability["Observability"]
        Prometheus[Prometheus]
        Grafana[Grafana]
        Jaeger[Jaeger]
    end

    Client --> LB
    LB --> G1
    LB --> G2
    LB --> G3

    G1 --> API
    G2 --> API
    G3 --> API

    API --> Service
    Service --> Engine
    Engine --> Allocator
    Allocator --> Coordinator
    Coordinator <--> Redis

    Engine --> Prometheus
    Prometheus --> Grafana

    G1 -. OpenTelemetry traces .-> Jaeger
    G2 -. OpenTelemetry traces .-> Jaeger
    G3 -. OpenTelemetry traces .-> Jaeger
```

The diagram represents the logical architecture. The request-processing components are wired inside each Spring Boot application instance, while Redis provides shared coordination state.

## 2. Application components

The application is organized into Java packages according to their responsibilities.

| Package | Responsibility |
|---|---|
| `traffic` | Traffic evaluation and decision processing |
| `traffic.api` | HTTP API endpoints |
| `allocation` | Capacity allocation strategies and allocation properties |
| `lease` | Lease coordination, lease storage abstractions, and distributed token-bucket operations |
| `policy` | Traffic policy management and policy storage |
| `quota` | Quota coordination |
| `config` | Application configuration and dependency wiring |
| `monitoring` | Application metrics |
| `lifecycle` | Application lifecycle and shutdown-related behavior |

### Traffic Controller

**Implementation:** `traffic.api.TrafficController`

The controller exposes the HTTP API used to evaluate incoming traffic.

The primary evaluation endpoint is:

```http
POST /api/v1/traffic/evaluate
```

It accepts a traffic evaluation request containing:

- Request ID
- Subject information
- Resource
- Request timestamp

The controller validates the incoming request, constructs the internal traffic request, delegates evaluation to the traffic control service, and returns the evaluation response.

### Traffic Control Service

**Implementation:** `traffic.DefaultTrafficControlService`

The service acts as the application-level entry point between the API layer and the traffic decision engine.

It delegates traffic evaluation to the decision engine and returns the resulting decision.

### Traffic Decision Engine

**Implementation:** `traffic.TrafficDecisionEngine`

The decision engine coordinates the traffic evaluation process.

It receives the following dependencies:

- `PolicyProvider`
- `QuotaCoordinator`
- `CapacityAllocator`
- `TrafficControlMetrics`
- `ObservationRegistry`
- `DistributedTokenBucket`

These dependencies allow the engine to work with traffic policies, quota coordination, capacity allocation, token-bucket operations, and observability.

### Capacity Allocator

**Implementation:** `allocation.InMemoryCapacityAllocator`

The capacity allocator coordinates the allocation of capacity through the configured allocation strategy and lease coordinator.

Its dependencies include:

- `LeaseCoordinator`
- `AllocationStrategy`
- `AllocationProperties`
- `LeaseStore`
- `Clock`

Despite its name, this implementation uses Redis-backed lease coordination through the `LeaseCoordinator` abstraction while maintaining an in-memory lease store.

### Redis Lease Coordinator

**Implementation:** `lease.RedisLeaseCoordinator`

This component implements both:

- `LeaseCoordinator`
- `DistributedTokenBucket`

It communicates with Redis through Spring Data Redis's `StringRedisTemplate`.

Its responsibilities include:

- Registering global capacity
- Acquiring distributed leases
- Consuming lease capacity
- Renewing leases
- Releasing leases
- Reclaiming expired leases
- Performing distributed token-bucket operations

Redis Lua scripts are used for critical atomic operations.

## 3. Dependency wiring

The main dependency wiring is defined in:

```text
config/TrafficControlConfiguration.java
```

This class creates and connects the application's main components.

The configuration includes:

| Bean | Implementation |
|---|---|
| `TrafficPolicy` | Default traffic policy |
| `PolicyStore` | `RedisPolicyStore` |
| `PolicyManagementService` | `DefaultPolicyManagementService` |
| `QuotaCoordinator` | `InMemoryQuotaCoordinator` |
| `LeaseCoordinator` | `RedisLeaseCoordinator` |
| `LeaseStore` | `InMemoryLeaseStore` |
| `CapacityAllocator` | `InMemoryCapacityAllocator` |
| `TrafficDecisionEngine` | `TrafficDecisionEngine` |
| `TrafficControlService` | `DefaultTrafficControlService` |
| `TrafficControlMetrics` | `TrafficControlMetrics` |
| `RedisKeyBuilder` | `RedisKeyBuilder` |

This is an important architectural distinction: Redis is used for shared coordination and policy persistence, but not every component uses Redis for its internal state.

For example, the configured quota coordinator and lease store are in-memory implementations.

## 4. Redis as the shared coordination layer

Redis allows multiple gateway instances to coordinate operations against shared state.

Without shared coordination, independently running gateway instances could maintain separate capacity or quota state and make decisions without knowing what other instances have consumed.

This implementation uses Redis for several responsibilities.

### Policy storage

The application creates a `RedisPolicyStore` using `StringRedisTemplate`.

The default traffic policy is initialized through this store.

### Global capacity

The lease coordinator registers global capacity in Redis.

This capacity is shared by gateway instances participating in the same coordination namespace and policy/resource combination.

### Distributed leases

A gateway can acquire a lease for a portion of the available global capacity.

Lease state contains information such as:

- Lease ID
- Owning node ID
- Allocated capacity
- Remaining capacity
- Issue timestamp
- Expiration timestamp

### Token bucket

The distributed token-bucket implementation stores shared bucket state in Redis.

The Lua script reads the current token count, calculates refill based on elapsed time, and atomically consumes a token when sufficient capacity is available.

The script uses Redis server time for the refill calculation so gateway clocks do not independently determine the shared bucket's refill time.

## 5. Request-processing flow

The following sequence describes the high-level evaluation path.

```mermaid
sequenceDiagram
    participant Client
    participant Controller as TrafficController
    participant Service as TrafficControlService
    participant Engine as TrafficDecisionEngine
    participant Allocator as CapacityAllocator
    participant Lease as RedisLeaseCoordinator
    participant Redis

    Client->>Controller: POST /api/v1/traffic/evaluate
    Controller->>Controller: Validate request
    Controller->>Service: Evaluate traffic request
    Service->>Engine: Evaluate request
    Engine->>Engine: Resolve traffic policy
    Engine->>Engine: Coordinate quota and capacity evaluation
    Engine->>Allocator: Allocate or use capacity
    Allocator->>Lease: Acquire / consume lease
    Lease->>Redis: Execute atomic Lua operation
    Redis-->>Lease: Operation result
    Lease-->>Allocator: Lease result
    Allocator-->>Engine: Capacity result
    Engine->>Engine: Determine traffic decision
    Engine-->>Service: Traffic decision
    Service-->>Controller: Evaluation result
    Controller-->>Client: TrafficEvaluationResponse
```

The diagram illustrates the component interactions at a high level. The exact internal decision path depends on the configured policy and allocation strategy.

### Evaluation response

The API returns a response containing:

| Field | Description |
|---|---|
| `status` | Evaluation result, such as `ALLOWED` or `REJECTED` |
| `reason` | Explanation for the decision |
| `remainingCapacity` | Remaining capacity reported by the evaluation |

A rejected traffic decision is a valid evaluation result. It does not necessarily represent an HTTP request failure.

## 6. Distributed gateway instances

The application can run multiple gateway instances using the same Redis coordination infrastructure.

For example:

| Instance | HTTP port | Node ID |
|---|---:|---|
| Gateway 1 | `8081` | `gateway-1` |
| Gateway 2 | `8082` | `gateway-2` |
| Gateway 3 | `8083` | `gateway-3` |

Each instance runs its own Spring Boot application context.

However, participating instances share Redis-backed policy and coordination state.

The node ID identifies the owner of a lease and is used when consuming, renewing, and releasing it.

The shared Redis state allows gateway instances to coordinate global capacity instead of independently treating the entire global capacity as their own.

## 7. Observability architecture

The system integrates metrics and distributed tracing.

### Metrics

Application metrics are exposed through Spring Boot Actuator:

```http
GET /actuator/prometheus
```

Prometheus scrapes the endpoint and Grafana can visualize the collected metrics.

### Distributed tracing

The application uses Micrometer Observation and OpenTelemetry with OTLP export.

Traces can be sent to Jaeger for inspection.

The lease coordinator also creates observations around operations such as:

- `redis.lease.acquire`
- `redis.lease.consume`
- `redis.lease.renew`
- `redis.lease.release`

This makes it possible to investigate the Redis coordination operations involved in a traffic evaluation.

## 8. Startup initialization

The application initializes its default traffic policy and registers global capacity during startup.

Two important components participate in this process:

**TrafficControlConfiguration**

- Creates the default traffic policy.
- Initializes the Redis policy store.
- Wires the lease coordinator and other application components.

**GlobalCapacityBootstrap**

- Implements Spring Boot's `ApplicationRunner`.
- Registers global capacity for the default policy and resource `/api/orders`.
- Retries registration when a runtime exception occurs.
- Fails application startup if registration does not succeed within the configured number of attempts.

This makes successful global capacity initialization part of application startup.

## 9. Architectural characteristics

The current implementation has the following characteristics:

| Area | Implementation |
|---|---|
| Application architecture | Spring Boot application with multiple gateway instances |
| Shared coordination | Redis |
| Policy persistence | Redis |
| Lease coordination | Redis Lua scripts |
| Token-bucket state | Redis |
| Quota coordinator | In-memory implementation |
| Lease store | In-memory implementation |
| Capacity allocator | In-memory implementation using the lease coordinator |
| Metrics | Micrometer and Prometheus |
| Tracing | OpenTelemetry and Jaeger |
| Deployment | Docker Compose and AWS deployment support |

The distinction between shared Redis state and in-memory application components is important when evaluating restart behavior, horizontal scaling, and production readiness.

## 10. Related documentation

- [System Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Failure Handling](failure-handling.md)
- [Configuration](../getting-started/configuration.md)
- [Monitoring](../guides/monitoring.md)