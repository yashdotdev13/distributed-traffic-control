# System Components

This page describes the main components of the Distributed Traffic Control system, their responsibilities, and how they collaborate to evaluate traffic requests.

The implementation is organized into Java packages that separate API handling, policy management, quota evaluation, capacity allocation, distributed lease coordination, and application lifecycle management.

## 1. Component overview

The application is organized around the following responsibilities:

| Component | Package | Responsibility |
|---|---|---|
| Traffic API | `traffic.api` | Accepts traffic evaluation requests |
| Traffic service | `traffic` | Exposes the traffic evaluation operation |
| Decision engine | `traffic` | Coordinates policy lookup and quota decisions |
| Policy management | `policy` | Registers, updates, activates, and retrieves policies |
| Policy storage | `policy` | Persists policies in Redis |
| Quota coordination | `quota` | Manages local quota state and quota algorithms |
| Capacity allocation | `allocation` | Acquires and manages quota leases |
| Lease coordination | `lease` | Coordinates distributed lease operations |
| Monitoring | `monitoring` | Records traffic-control metrics |
| Lifecycle management | `lifecycle` | Releases active leases during application shutdown |

## 2. High-level component interaction

The following diagram illustrates the main request path and the supporting components.

```mermaid
flowchart TD
    Client[Client]
    API[TrafficController]
    Service[DefaultTrafficControlService]
    Engine[TrafficDecisionEngine]
    Policy[PolicyProvider]
    RedisPolicy[RedisPolicyStore]
    Quota[QuotaCoordinator]
    Allocator[CapacityAllocator]
    LeaseStore[LeaseStore]
    LeaseCoordinator[LeaseCoordinator]
    Redis[Redis]
    Metrics[TrafficControlMetrics]

    Client --> API
    API --> Service
    Service --> Engine

    Engine --> Policy
    Policy --> RedisPolicy
    RedisPolicy --> Redis

    Engine --> Quota
    Engine --> Allocator
    Allocator --> LeaseStore
    Allocator --> LeaseCoordinator
    LeaseCoordinator --> Redis

    Engine --> Metrics
```

For `TOKEN_BUCKET` policies, the decision engine uses the `DistributedTokenBucket` abstraction directly. The configured implementation is `RedisLeaseCoordinator`, which executes the distributed token-bucket operation in Redis.

## 3. Traffic API layer

**Package:** `traffic.api`

The API layer exposes the HTTP endpoints used by clients.

### TrafficController

`TrafficController` handles traffic evaluation requests.

**Endpoint:**

```http
POST /api/v1/traffic/evaluate
```

Its responsibilities are:

1. Accept a `TrafficEvaluationRequest`.
2. Validate the request body.
3. Convert the incoming subject into a `TrafficSubject`.
4. Construct a domain-level `TrafficRequest`.
5. Delegate evaluation to `TrafficControlService`.
6. Convert the resulting `TrafficDecision` into an HTTP response.

The controller does not implement quota algorithms or communicate with Redis directly.

### Request model

`TrafficEvaluationRequest` contains:

| Field | Description |
|---|---|
| `requestId` | Identifier for the traffic request |
| `subject` | Subject making the request |
| `resource` | Resource being accessed |
| `requestedAt` | Request timestamp |

The nested subject request contains:

- `subjectId`
- `type`

Supported subject types are:

- `USER`
- `API_KEY`
- `IP_ADDRESS`
- `TENANT`

### Response model

`TrafficEvaluationResponse` contains:

| Field | Description |
|---|---|
| `status` | `ALLOWED` or `REJECTED` |
| `reason` | Explanation of the decision |
| `remainingCapacity` | Remaining quota capacity reported by the evaluation |

The controller returns the evaluation result with HTTP 200. A `REJECTED` decision is an application-level traffic-control outcome, not necessarily an HTTP error.

## 4. Traffic service layer

**Package:** `traffic`

### TrafficControlService

`TrafficControlService` defines the application-level operation:

```java
TrafficDecision evaluate(TrafficRequest request);
```

It separates the API layer from the decision engine implementation.

### DefaultTrafficControlService

`DefaultTrafficControlService` is the current implementation.

It validates that the request is not null and delegates evaluation to `TrafficDecisionEngine`.

This keeps the service layer small while allowing the decision engine to own the evaluation workflow.

## 5. Traffic decision engine

**Class:** `TrafficDecisionEngine`

The decision engine is the central orchestration component of the application.

It coordinates:

- Policy lookup
- Policy activation checks
- Quota consumption
- Capacity allocation
- Lease consumption
- Decision metrics
- Observations for important operations

### Evaluation workflow

The engine follows this general workflow:

1. Look up the applicable traffic policy.
2. Reject the request if no policy is found.
3. Reject the request if the policy is inactive.
4. Construct a quota identity from the policy, subject, and resource.
5. Select the evaluation path based on the policy type.
6. Return an `ALLOWED` or `REJECTED` decision.

### Policy-specific execution paths

The implementation has two important execution paths.

**A. TOKEN_BUCKET**

For a `TOKEN_BUCKET` policy:

1. The engine requires a `DistributedTokenBucket` implementation.
2. It creates a `GlobalCapacityKey` from the policy ID and resource.
3. It calls `tryConsume()` on the distributed token-bucket implementation.
4. A non-negative result means the request is allowed.
5. A negative result means the quota is exhausted and the request is rejected.

The configured distributed implementation is `RedisLeaseCoordinator`, which performs the token-bucket operation using Redis.

**B. Other policy types**

For non-token-bucket policies:

1. The engine calls `QuotaCoordinator.tryConsume()`.
2. If quota is available, the request is allowed.
3. If quota is exhausted, the engine attempts to allocate a lease.
4. If allocation fails, the request is rejected.
5. If allocation succeeds, the engine attempts to consume capacity from that lease.
6. The final result determines whether the request is allowed or rejected.

The engine also records decision duration and outcome metrics when monitoring is configured.

## 6. Policy management

**Package:** `policy`

Policy components define how traffic should be evaluated.

### TrafficPolicy

`TrafficPolicy` represents a traffic-control policy.

It contains:

- Policy ID
- Name
- Policy type
- Status
- Capacity
- Refill rate
- Optional window duration
- Creation timestamp

Supported policy types:

| Policy type | Description |
|---|---|
| `TOKEN_BUCKET` | Token-bucket rate limiting |
| `FIXED_WINDOW` | Fixed time-window quota |
| `SLIDING_WINDOW` | Sliding time-window quota |

Policy status can be:

- `ACTIVE`
- `INACTIVE`

### PolicyManagementService

This interface defines policy-management operations:

- Register a policy
- Find a policy
- List registered policies
- Update a policy
- Activate a policy
- Deactivate a policy
- Remove a policy
- Set the default policy

`DefaultPolicyManagementService` implements these operations by delegating storage operations to `PolicyStore`.

### RedisPolicyStore

`RedisPolicyStore` implements both `PolicyStore` and `PolicyProvider`.

It is responsible for storing and retrieving policies using `StringRedisTemplate`.

The implementation supports:

- Resource-level policies
- Subject-and-resource-specific policies
- Default policies
- Listing registered resource policies
- Removing policies
- Initializing a default policy only when one does not already exist

Policy lookup follows this precedence:

1. Subject-and-resource-specific policy
2. Resource-level policy
3. Default policy

Policies are serialized into a Base64-encoded representation before being stored in Redis.

### PolicyController

`PolicyController` exposes policy-management endpoints under:

```http
/api/v1/policies
```

It supports creating, listing, updating, deleting, activating, and deactivating policies.

## 7. Quota coordination

**Package:** `quota`

Quota coordination manages quota state and delegates consumption to the appropriate algorithm.

### QuotaCoordinator

This interface defines the operation:

```java
QuotaConsumptionResult tryConsume(
    QuotaKey quotaKey,
    TrafficPolicy policy
);
```

### InMemoryQuotaCoordinator

The current implementation is `InMemoryQuotaCoordinator`.

It maintains quota state in a `ConcurrentHashMap` and synchronizes access to individual quota objects during consumption.

Quota identity is constructed from:

- Policy ID
- Subject type
- Subject ID
- Resource

The coordinator resolves the algorithm using `InMemoryTrafficControlAlgorithmResolver`.

### Quota algorithms

The implementation contains the following algorithms:

| Algorithm | Implementation | Behavior |
|---|---|---|
| Token bucket | `TokenBucketTrafficControlAlgorithm` | Refills tokens according to elapsed time |
| Fixed window | `FixedWindowTrafficControlAlgorithm` | Resets capacity when the configured window expires |
| Sliding window | `SlidingWindowTrafficControlAlgorithm` | Removes expired request timestamps and evaluates the active window |

**Important implementation detail:** `InMemoryQuotaCoordinator` is an in-memory implementation. The current Spring configuration also provides a separate Redis-backed token-bucket path through `DistributedTokenBucket`. These should not be described as equivalent distributed implementations.

## 8. Capacity allocation

**Package:** `allocation`

Capacity allocation manages leases used by the non-token-bucket quota evaluation path.

### CapacityAllocator

The interface defines three operations:

```java
Optional<QuotaLease> allocate(
    TrafficPolicy policy,
    QuotaKey quotaKey
);

LeaseConsumptionResult tryConsume(
    QuotaLease lease,
    Instant currentTime
);

void releaseAll();
```

### InMemoryCapacityAllocator

`InMemoryCapacityAllocator` is the configured implementation.

Its responsibilities include:

- Reusing a valid locally stored lease
- Removing and releasing stale leases
- Determining the capacity to request
- Requesting a new lease from `LeaseCoordinator`
- Tracking acquired leases through `LeaseStore`
- Consuming capacity from a lease
- Releasing leases during shutdown

It uses a lifecycle lock to coordinate allocation, consumption, and shutdown operations.

### AllocationStrategy

`AllocationStrategy` determines how much capacity should be requested for a lease.

The current default implementation is `FixedAllocationStrategy`.

Its configured behavior is to allocate the smaller of:

- The policy capacity
- The configured lease capacity

This allows lease allocation size to be bounded independently of the total policy capacity.

## 9. Lease coordination

**Package:** `lease`

Lease components manage distributed capacity reservations.

### LeaseCoordinator

This interface defines the distributed lease operations used by the allocator.

The implementation includes operations for:

- Acquiring a lease
- Consuming lease capacity
- Renewing a lease
- Releasing a lease

### RedisLeaseCoordinator

`RedisLeaseCoordinator` is the configured implementation.

It uses:

- `StringRedisTemplate`
- `RedisKeyBuilder`
- `Clock`
- `ObservationRegistry`

It implements both `LeaseCoordinator` and `DistributedTokenBucket`.

Redis Lua scripts are used for atomic operations, including lease acquisition, lease consumption, renewal, release, expired-lease reclamation, and distributed token-bucket consumption.

For the distributed token-bucket operation, Redis server time is used so that gateway instances rely on a shared time source.

### LeaseStore

`LeaseStore` defines local lease-storage operations.

The current implementation is `InMemoryLeaseStore`.

It maintains the leases known to an application instance. It should not be confused with the Redis-backed distributed lease state managed by `RedisLeaseCoordinator`.

### QuotaLease

`QuotaLease` represents a lease associated with a quota key and includes the lease information required for allocation and consumption.

### Other lease components

- `LeaseConsumptionResult` represents the result of a lease-consumption operation.
- `GlobalCapacityKey` identifies the global capacity associated with a policy and resource.
- `DistributedTokenBucket` defines the distributed token-bucket consumption abstraction.

## 10. Monitoring

**Package:** `monitoring`

`TrafficControlMetrics` provides the metrics integration used by the decision engine.

The decision engine records outcomes such as:

- Allowed requests
- Rejected requests
- Quota exhaustion
- Lease allocation attempts
- Lease allocation successes
- Lease allocation failures
- Decision duration

The engine also creates observations around operations such as policy lookup, quota evaluation, lease allocation, and lease consumption when an `ObservationRegistry` is available.

For details about metrics, tracing, and dashboards, see the [Monitoring guide](../guides/monitoring.md).

## 11. Application lifecycle management

**Package:** `lifecycle`

### CapacityAllocatorShutdownHandler

`CapacityAllocatorShutdownHandler` listens for Spring's `ContextClosedEvent`.

When the application shuts down, it invokes:

```java
capacityAllocator.releaseAll();
```

This allows the allocator to release active leases owned by the current node before the application exits.

The handler logs successful cleanup and logs failures if lease release encounters an exception.

See [Graceful Shutdown](../operations/graceful-shutdown.md) for the operational details.

## 12. Spring configuration and dependency wiring

`TrafficControlConfiguration` is responsible for constructing the core application components.

The current configuration wires the following implementations:

| Abstraction | Configured implementation |
|---|---|
| `PolicyStore` | `RedisPolicyStore` |
| `PolicyProvider` | `RedisPolicyStore` |
| `PolicyManagementService` | `DefaultPolicyManagementService` |
| `QuotaCoordinator` | `InMemoryQuotaCoordinator` |
| `LeaseCoordinator` | `RedisLeaseCoordinator` |
| `LeaseStore` | `InMemoryLeaseStore` |
| `CapacityAllocator` | `InMemoryCapacityAllocator` |
| `AllocationStrategy` | `FixedAllocationStrategy` |
| `TrafficControlService` | `DefaultTrafficControlService` |
| `DistributedTokenBucket` | `RedisLeaseCoordinator` |

The configuration also supplies a UTC `Clock`, a `RedisKeyBuilder`, the default traffic policy, and the monitoring dependencies.

This table describes the configured application wiring, not every implementation available in the source tree. For example, `InMemoryPolicyProvider` and `InMemoryLeaseCoordinator` exist as alternative implementations but are not the configured production-path implementations described above.

## 13. Design boundaries and implementation notes

A few implementation details are important when reasoning about the current architecture:

- Policy persistence is Redis-backed through `RedisPolicyStore`.
- Distributed lease operations are Redis-backed through `RedisLeaseCoordinator`.
- The local quota coordinator stores quota state in application memory.
- The local lease store tracks leases known to an application instance.
- `TOKEN_BUCKET` evaluation uses the distributed Redis-backed token-bucket path.
- Other policy types use the configured quota coordinator and can fall back to lease allocation.
- The shutdown handler asks the allocator to release active leases owned by the current node.

These boundaries matter when evaluating horizontal scaling, state consistency, and failure behavior. A component being used by multiple gateway instances does not automatically make its internal state distributed.

## Related documentation

- [Architecture Overview](overview.md)
- [Distributed Coordination](distributed-coordination.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Failure Handling](failure-handling.md)
- [Monitoring](../guides/monitoring.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)