# Lease Lifecycle

A quota lease is a temporary reservation of shared capacity for an application node. Lease allocation reduces the capacity available to other nodes; consuming a lease uses its reserved capacity without requiring a new global allocation for every request.

In v2, the lease contracts and in-memory implementations live in the core module. The Redis module provides a shared implementation for multi-instance coordination.

## 1. Main components

| Component | Responsibility |
|---|---|
| `CapacityAllocator` | Obtains, reuses, consumes, and releases leases for an application instance |
| `InMemoryCapacityAllocator` | Provided allocator implementation; tracks leases locally |
| `LeaseStore` | Stores leases known to the current process |
| `InMemoryLeaseStore` | Local `ConcurrentHashMap`-backed lease store |
| `LeaseCoordinator` | Contract for capacity registration and distributed lease operations |
| `InMemoryLeaseCoordinator` | Process-local lease coordination implementation |
| `RedisLeaseCoordinator` | Redis-backed lease coordination implementation |
| `QuotaLease` | Lease identity, owner, allocated capacity, remaining capacity, and timestamps |
| `AllocationStrategy` | Determines how much capacity to request for a lease |

The allocator's local lease store is not the shared capacity store. With Redis coordination, the lease record and global capacity are stored in Redis while each process tracks the leases it is currently using.

## 2. Conceptual lifecycle

```mermaid
stateDiagram-v2
    [*] --> Requested
    Requested --> Active: Lease acquired
    Requested --> Unavailable: Capacity unavailable
    Active --> Active: Capacity consumed
    Active --> Released: Explicit release
    Active --> Released: Capacity exhausted
    Active --> Expired: Expiry reached
    Expired --> Reclaimed: Recovery operation
    Unavailable --> [*]
    Released --> [*]
    Reclaimed --> [*]
```

This is a conceptual view. The implementation does not persist a separate state field for every state shown.

## 3. Lease data

`QuotaLease` contains:

| Field | Meaning |
|---|---|
| `leaseId` | Unique lease identifier |
| `quotaKey` | Policy, subject, and resource identity |
| `nodeId` | Node that owns the lease |
| `allocatedCapacity` | Capacity reserved when the lease was acquired |
| `remainingCapacity` | Capacity still available to consume |
| `issuedAt` | Lease creation timestamp |
| `expiresAt` | Lease expiration timestamp |

A lease must have a positive allocated capacity and an expiry later than its issue time. The model supports checking expiry and remaining capacity, consuming one unit, and extending its expiry.

## 4. Allocation

`InMemoryCapacityAllocator.allocate(policy, quotaKey)` performs the local allocation workflow under a lifecycle lock:

1. Return an empty result if shutdown has started.
2. Determine the requested lease size using the configured `AllocationStrategy`.
3. Look for a locally tracked lease for the quota key.
4. Remove an expired local lease entry.
5. Reuse an active lease when it has remaining capacity and its node and allocation size are compatible.
6. If an active lease is incompatible, ask the coordinator to release it. If release fails, do not request a replacement.
7. Ask the coordinator to acquire a new lease.
8. Save a successfully acquired lease in the local store.

The coordinator returns an empty result when the requested capacity cannot be allocated. Redis or other infrastructure exceptions may instead propagate from the underlying implementation.

```mermaid
sequenceDiagram
    participant Caller
    participant Allocator as CapacityAllocator
    participant Store as Local LeaseStore
    participant Coordinator as LeaseCoordinator
    participant Redis

    Caller->>Allocator: allocate(policy, quotaKey)
    Allocator->>Store: find(quotaKey)
    alt Existing lease is compatible
        Store-->>Allocator: Existing lease
        Allocator-->>Caller: Existing lease
    else No reusable lease
        Allocator->>Coordinator: acquireLease(...)
        opt Redis-backed coordinator
            Coordinator->>Redis: Atomic acquisition script
            Redis-->>Coordinator: Acquisition result
        end
        Coordinator-->>Allocator: Lease or empty
        opt Lease acquired
            Allocator->>Store: save(lease)
        end
        Allocator-->>Caller: Lease or empty
    end
```

The default fixed allocation strategy bounds the requested lease size by the policy capacity and configured lease capacity.

## 5. Consumption

The allocator delegates consumption to `LeaseCoordinator.tryConsume(lease, nodeId, currentTime)`.

The coordinator checks lease existence, node ownership, expiry, and remaining capacity. The Redis implementation performs the checks and decrement atomically in a Lua script, using Redis server time for expiry validation.

The Redis script's negative result codes represent expected lease-state outcomes:

| Code | Meaning |
|---:|---|
| `-1` | Lease does not exist |
| `-2` | Lease belongs to another node |
| `-3` | Lease has expired |
| `-4` | Invalid request or insufficient remaining capacity |

The coordinator maps these to an unsuccessful `LeaseConsumptionResult`. They are not equivalent to a Redis connection exception.

The allocator responds as follows:

- If consumption succeeds and capacity remains, it keeps the lease in the local store.
- If consumption succeeds and remaining capacity reaches zero, it removes the local entry and attempts to release the distributed lease.
- If consumption fails, it removes the local entry and attempts to release the lease.

A release attempt can itself fail. Do not assume that removing a local entry proves the distributed lease was released.

## 6. Renewal

The `LeaseCoordinator` contract supports:

```java
boolean renewLease(
    QuotaLease lease,
    String nodeId,
    Duration extension
);
```

The Redis implementation checks that the lease exists, belongs to the requesting node, has not expired, and receives a positive extension. The expiry is extended relative to the existing expiry timestamp, and the expiry registry is updated atomically.

Although the coordinator supports renewal, `InMemoryCapacityAllocator` does not automatically schedule or invoke renewal. Applications should not assume that leases are renewed in the background.

## 7. Release

A release returns unused capacity to the global capacity pool.

The Redis release script checks that the lease exists and belongs to the owner, reads its remaining capacity, deletes the lease record, removes it from the expiry registry, and returns the unused capacity to the global pool when that key exists.

The allocator attempts release when:

- An active but incompatible lease must be replaced.
- Lease consumption fails.
- A successful consumption exhausts the lease.
- The allocator's `releaseAll()` method is called.

The coordinator returns a boolean result. A false result means the release was not confirmed; an infrastructure exception may also be thrown.

## 8. Expiration and recovery

A lease is expired when the current time is at or after its expiry timestamp.

Both in-memory and Redis coordinators support expired-lease recovery. In the Redis implementation, expiry timestamps are maintained in a sorted-set registry. The recovery script finds expired entries, returns their unused capacity to the global pool when that pool key exists, deletes the lease records, and removes the registry entries.

Recovery is exposed explicitly through:

```java
int recoverExpiredLeases(GlobalCapacityKey capacityKey);
```

The Redis acquisition script also reclaims expired entries during a later acquisition. The implementation does not depend on a dedicated background expiry worker. If no acquisition or explicit recovery operation runs, expired records can remain until recovery is triggered.

## 9. Local tracking and process restarts

`InMemoryLeaseStore` uses a `ConcurrentHashMap` keyed by `QuotaKey`. It tracks leases known to the current allocator instance.

With Redis coordination, a process restart clears this local map but does not automatically delete the corresponding Redis lease. The distributed lease remains subject to its expiry and recovery behavior. Unused capacity can therefore remain reserved until the lease expires and is reclaimed, unless the application has released it before shutdown.

The in-memory coordinator is different: its global capacity and active leases are also process-local and disappear when the process stops. It does not coordinate capacity across replicas.

## 10. Shutdown and explicit cleanup

`CapacityAllocator.releaseAll()` is the allocator's cleanup operation. It:

1. Acquires the allocator lifecycle lock.
2. Marks the allocator as shutting down.
3. Iterates over locally tracked leases owned by the configured node.
4. Attempts to release each lease through the coordinator.
5. Removes local entries only when release succeeds.
6. Collects runtime failures and throws an aggregated `IllegalStateException` if any releases fail.

After shutdown begins, new allocations return empty and consumption attempts throw an `IllegalStateException`.

**Integration note:** The core allocator exposes `releaseAll()`, but the v2 starter auto-configuration does not itself guarantee that a Spring shutdown listener invokes it. If graceful release on application shutdown is required, the consuming application should arrange to call `releaseAll()` as part of its lifecycle. Lease expiry and recovery remain important safeguards when a process terminates unexpectedly.

## 11. Concurrency and ownership

| Safeguard | Scope and purpose |
|---|---|
| Allocator lifecycle lock | Serializes allocation, consumption, and shutdown within one allocator instance |
| `ConcurrentHashMap` | Supports concurrent access to local lease tracking |
| Redis Lua scripts | Makes individual distributed lease mutations atomic in Redis |
| Node ownership checks | Prevents a different node from consuming, renewing, or releasing a lease as its owner |
| Lease expiry | Bounds the lifetime of a reservation |

The allocator lock is local to one process. Cross-instance coordination comes from the shared Redis implementation, not from the local lock or lease store.

## 12. Lease allocation versus distributed token bucket

Not every traffic-control request uses a `QuotaLease`.

The distributed token-bucket path uses the `DistributedTokenBucket` abstraction, implemented by `RedisLeaseCoordinator` in the Redis module. It consumes tokens directly through a Redis Lua script and does not allocate a `QuotaLease` for each token-bucket request.

The lease lifecycle in this guide describes the capacity-allocation path. The distributed token-bucket path is described in [Distributed Coordination](distributed-coordination.md).

## Related documentation

- [Architecture Overview](overview.md)
- [Architecture Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Failure Handling](failure-handling.md)
- [Getting Started: Configuration](../getting-started/configuration.md)
