# Lease Lifecycle

This document explains how quota leases are allocated, consumed, released, and reclaimed in Distributed Traffic Control.

A lease represents a temporary allocation of shared quota capacity to a gateway node. Instead of coordinating every request against the global capacity pool, a gateway can consume capacity from its allocated lease.

The implementation combines:

- Redis-backed coordination for shared lease state.
- An in-memory lease store for tracking leases within each gateway.
- Atomic Redis Lua scripts for lease operations.
- Explicit lease release when capacity is exhausted or the application shuts down.
- Expiration-based reclamation as a recovery mechanism.

## 1. Lease lifecycle overview

A lease moves through a lifecycle that starts with allocation and ends with release or expiration.

```mermaid
stateDiagram-v2
    [*] --> AllocationRequested
    AllocationRequested --> Active: Capacity acquired
    AllocationRequested --> AllocationUnavailable: Insufficient capacity
    AllocationUnavailable --> [*]

    Active --> Active: Capacity consumed
    Active --> Released: Capacity exhausted
    Active --> Released: Explicit release
    Active --> Expired: Lease expires
    Active --> Released: Graceful shutdown

    Expired --> Reclaimed: Later acquisition reclaims unused capacity
    Released --> [*]
    Reclaimed --> [*]
```

The state diagram describes the conceptual lifecycle. The implementation does not persist a separate state field for every state shown.

## 2. Lease data model

The `QuotaLease` class represents a lease.

| Field | Description |
|---|---|
| `leaseId` | Unique identifier for the lease |
| `quotaKey` | Identifies the policy, subject, and resource quota |
| `nodeId` | Gateway node that owns the lease |
| `allocatedCapacity` | Total capacity allocated to the lease |
| `remainingCapacity` | Capacity that has not yet been consumed |
| `issuedAt` | Lease creation timestamp |
| `expiresAt` | Lease expiration timestamp |

The constructor validates that:

- Required identifiers and timestamps are not null.
- Allocated capacity is greater than zero.
- Expiration occurs after issuance.

The model also provides operations to check expiration, check remaining capacity, consume capacity, and extend the expiration timestamp.

## 3. Local lease tracking

Each gateway maintains its own local lease store through `InMemoryLeaseStore`.

```mermaid
flowchart TD
    A[Gateway Node] --> B[InMemoryCapacityAllocator]
    B --> C[InMemoryLeaseStore]
    C --> D[ConcurrentHashMap]
    D --> E[QuotaKey to QuotaLease]
    B --> F[LeaseCoordinator]
    F --> G[(Redis)]
```

The store uses a `ConcurrentHashMap` keyed by `QuotaKey`.

Its responsibilities are:

- `find(quotaKey)`: Find a locally tracked lease.
- `findAll()`: Return a snapshot of locally tracked leases.
- `save(lease)`: Store or replace a lease for its quota key.
- `remove(quotaKey)`: Remove the local lease entry.

The local store is not the distributed source of truth. Redis coordinates shared capacity and lease state across gateway nodes.

This distinction is important: a gateway restart loses its in-memory lease tracking, but Redis may still contain the corresponding distributed lease until it is released or expires.

## 4. Lease allocation

Lease allocation is performed by `InMemoryCapacityAllocator.allocate()`.

The allocator synchronizes lifecycle operations using a `lifecycleLock`.


The allocation process is:

1. Check whether the allocator is shutting down. If so, return an empty result.
2. Read the current time from the configured `Clock`.
3. Determine the requested allocation size using the configured `AllocationStrategy`.
4. Look for an existing lease for the requested `QuotaKey`.
5. If the existing lease has expired, remove the stale local entry without attempting to release it.
6. If the existing lease is active, has remaining capacity, and matches the required allocation capacity and configured node, reuse it.
7. If the existing lease is active but incompatible, attempt to release it through the coordinator.
8. If releasing an incompatible lease fails, retain the local entry and do not acquire a replacement.
9. Request a new lease from `LeaseCoordinator`.
10. Save the newly acquired lease in the local store.


```mermaid
sequenceDiagram
    participant T as TrafficDecisionEngine
    participant A as InMemoryCapacityAllocator
    participant S as InMemoryLeaseStore
    participant C as LeaseCoordinator
    participant R as Redis

    T->>A: allocate(policy, quotaKey)
    A->>A: Check shutdown state
    A->>A: Read current time
    A->>A: Determine allocation capacity
    A->>S: find(quotaKey)

    alt Existing lease is active and compatible
        S-->>A: Existing lease
        A-->>T: Existing lease

    else Existing lease is expired
        S-->>A: Expired lease
        A->>S: remove(quotaKey)
        Note over A: No release attempted for expired lease
        A->>C: acquireLease(...)
        C->>R: Execute atomic acquisition script
        R-->>C: Acquisition result
        C-->>A: Lease result

    else Existing lease is active but incompatible
        S-->>A: Existing lease
        A->>C: releaseLease(existingLease)
        C->>R: Execute release operation
        R-->>C: Release result

        alt Release succeeds
            A->>S: remove(quotaKey)
            A->>C: acquireLease(...)
            C->>R: Execute atomic acquisition script
            R-->>C: Acquisition result
            C-->>A: Lease result

        else Release fails
            Note over A: Retain existing local lease
            A-->>T: Empty result
        end

    else No existing lease
        S-->>A: Empty result
        A->>C: acquireLease(...)
        C->>R: Execute atomic acquisition script
        R-->>C: Acquisition result
        C-->>A: Lease result
    end

    opt New lease acquired
        A->>S: save(lease)
        A-->>T: Lease
    end
```

### Allocation capacity

The requested lease capacity is determined by the configured allocation strategy.

The allocator passes the following information to the coordinator:

- Quota identity.
- Gateway node identifier.
- Requested capacity.
- Configured lease duration.

The Redis coordinator then performs the global capacity check and lease creation atomically.

If sufficient capacity is unavailable, allocation returns an empty result rather than creating a lease.

## 5. Lease consumption

Once a lease is available, the gateway can consume capacity from it.

`InMemoryCapacityAllocator.tryConsume()` delegates consumption to `LeaseCoordinator`, passing:

- The lease.
- The configured gateway node ID.
- The request timestamp.

The Redis implementation validates the lease before decrementing its remaining capacity.

The operation checks:

1. Whether the lease exists.
2. Whether the requesting node owns the lease.
3. Whether the lease has expired.
4. Whether remaining capacity is available.

The operation is atomic through a Redis Lua script.

The result is represented by `LeaseConsumptionResult`, which contains:

- `consumed`: Whether capacity was successfully consumed.
- `remainingCapacity`: The remaining capacity returned by the coordinator.

### Consumption outcomes

| Outcome | Allocator behavior |
|---|---|
| Consumption succeeds and capacity remains | Keep the lease in the local store |
| Consumption succeeds and capacity reaches zero | Remove the local entry and release the lease |
| Consumption fails | Remove the local entry and attempt to release the lease |

When capacity reaches zero, the allocator releases the lease so that the remaining global capacity can be managed by the coordinator.

A failed consumption also causes the allocator to discard its local lease entry. The coordinator's release operation determines whether the distributed lease can actually be released.

## 6. Lease renewal

The `LeaseCoordinator` interface exposes:

```java
boolean renewLease(
    QuotaLease lease,
    String nodeId,
    Duration extension
);
```

The Redis implementation validates the lease, node ownership, and extension duration before executing the renewal script.

The renewal operation:

1. Checks that the lease exists.
2. Verifies that the requesting node owns it.
3. Rejects an already expired lease.
4. Requires a positive extension.
5. Extends the existing expiration timestamp.
6. Updates the lease expiration registry.

The expiration is extended relative to the existing expiration timestamp, not relative to the current time.

**Implementation note:** Although lease renewal is supported by the coordinator, the inspected `InMemoryCapacityAllocator` does not schedule or invoke automatic renewal. The current allocator relies on the configured lease duration and obtains another lease when its locally tracked lease is no longer usable.

## 7. Lease release

Lease release returns unused capacity to the shared global capacity pool.

The Redis release operation validates the lease and its owner, then performs the following actions atomically:

1. Read the lease's remaining capacity.
2. Delete the lease record.
3. Remove the lease from the expiration registry.
4. Return the unused capacity to the global pool, if the global capacity key exists.

The operation returns a result indicating whether the lease was released.

### Release triggers

The current allocator releases leases in three main situations:

- An active but incompatible lease is successfully released before replacement.
- Consumption fails.
- Consumption succeeds but exhausts the lease.

The allocator also releases locally tracked leases during graceful shutdown.

## 8. Lease expiration and reclamation

A lease is expired when the current time is equal to or later than its `expiresAt` timestamp.

The Redis coordinator maintains an expiration registry using a sorted set. Lease expiration timestamps are used as sorted-set scores.

During a later lease acquisition, the Redis acquisition script:

1. Finds lease entries whose expiration timestamps are at or before the acquisition time.
2. Reads their remaining capacity.
3. Returns unused capacity to the global pool.
4. Deletes the expired lease records.
5. Removes the expired entries from the registry.
6. Continues with the new acquisition request.

This allows unused capacity from expired leases to become available again.

**Important:** The inspected implementation performs this reclamation as part of a subsequent lease-acquisition operation. It does not use a dedicated background expiration worker.

Consequently, expired lease records may remain in Redis until another acquisition triggers reclamation.

## 9. Graceful shutdown

The application includes a `CapacityAllocatorShutdownHandler` that listens for Spring's `ContextClosedEvent`.

When the application context closes, the handler calls:

```java
capacityAllocator.releaseAll();
```

The allocator performs the following steps:

1. Acquires the lifecycle lock.
2. Returns immediately if shutdown has already started.
3. Marks itself as shutting down.
4. Retrieves locally tracked leases.
5. Processes leases owned by the current gateway node.
6. Attempts to release each lease through the coordinator.
7. Removes a lease from the local store when release succeeds.
8. Collects runtime failures and throws an aggregated exception if any releases fail.

The allocator also rejects new allocations during shutdown and throws an `IllegalStateException` if consumption is attempted after shutdown has started.

```mermaid
sequenceDiagram
    participant S as Spring Application Context
    participant H as CapacityAllocatorShutdownHandler
    participant A as InMemoryCapacityAllocator
    participant L as InMemoryLeaseStore
    participant C as LeaseCoordinator
    participant R as Redis

    S->>H: ContextClosedEvent
    H->>A: releaseAll()
    A->>A: Acquire lifecycle lock
    A->>A: Set shuttingDown = true
    A->>L: findAll()
    L-->>A: Locally tracked leases

    loop Each lease owned by this node
        A->>C: releaseLease(lease)
        C->>R: Execute atomic release script
        R-->>C: Release result
        C-->>A: Released / not released
        opt Release succeeded
            A->>L: remove(quotaKey)
        end
    end

    A-->>H: Completion or aggregated failure
    H-->>S: Log shutdown result
```

The shutdown handler catches runtime exceptions and logs a failure rather than propagating them further through the event listener.

### Shutdown failure behavior

If a release operation fails:

- The allocator records the exception.
- It continues attempting to release the remaining leases.
- It aggregates failures into an `IllegalStateException`.
- The shutdown handler logs the aggregated failure.

A failed release is not treated as a successful release. The distributed lease may remain until it expires and is reclaimed by a subsequent acquisition.

## 10. Concurrency and ownership safeguards

The implementation uses multiple safeguards to protect lease operations.

| Safeguard | Purpose |
|---|---|
| `lifecycleLock` | Serializes allocator lifecycle operations |
| `ConcurrentHashMap` | Supports concurrent access to local lease tracking |
| Redis Lua scripts | Makes distributed lease operations atomic |
| Node ownership validation | Prevents another node from consuming or renewing a lease it does not own |
| Lease expiration | Limits how long an allocation remains valid |
| Idempotent shutdown guard | Prevents repeated shutdown processing |

The local lock protects one allocator instance. It does not coordinate different gateway processes. Cross-node coordination is provided by Redis.

## 11. Lease lifecycle versus distributed token bucket

Not every traffic decision follows the lease lifecycle described above.

The `TrafficDecisionEngine` has a direct distributed token-bucket path. For token-bucket policies, it can invoke `DistributedTokenBucket.tryConsume()` directly, which is implemented by `RedisLeaseCoordinator` using a Redis Lua script.

That path does not allocate a `QuotaLease` for every gateway before consuming a token.

The lease lifecycle described in this document applies to the capacity-allocation path. The direct distributed token-bucket path is covered in the distributed coordination documentation.

## 12. Related documentation

- [Architecture Overview](overview.md)
- [Architecture Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Failure Handling](failure-handling.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Redis Operations](../operations/redis-operations.md)