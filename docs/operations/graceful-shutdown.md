# Graceful Shutdown

Graceful shutdown helps a gateway release its allocated capacity before it stops serving traffic.

In Distributed Traffic Control, a gateway may hold multiple distributed quota leases. If the gateway shuts down normally, those leases should be released so that unused capacity can return to the shared Redis capacity pool.

This page explains the shutdown lifecycle, implementation behavior, operational considerations, and failure scenarios.

## 1. Why graceful shutdown matters

Consider a deployment with three gateway instances:

```mermaid
flowchart TB
    G1["Gateway 1"]
    G2["Gateway 2"]
    G3["Gateway 3"]
    R[("Redis - Global Capacity")]

    G1 --> R
    G2 --> R
    G3 --> R

    G2 -. "Shutdown" .-> S["Release locally tracked leases"]
    S --> R
```

Each gateway can acquire a portion of shared global capacity.

When a gateway shuts down, any unused capacity in its active leases should be returned to Redis. Otherwise, that capacity may remain unavailable until the corresponding leases expire and are reclaimed.

Graceful shutdown reduces this delay by attempting to release leases explicitly.

## 2. Shutdown implementation

The project implements shutdown handling through:

```text
CapacityAllocatorShutdownHandler
```

The handler listens for Spring's `ContextClosedEvent`.

When the application context closes, it invokes:

```java
capacityAllocator.releaseAll();
```

The responsibility is divided between two components:

| Component | Responsibility |
|---|---|
| `CapacityAllocatorShutdownHandler` | Detects application context shutdown |
| `InMemoryCapacityAllocator` | Coordinates release of locally tracked leases |

The handler catches runtime exceptions and logs failures rather than allowing them to escape from the shutdown callback.

## 3. Shutdown lifecycle

The shutdown process follows this sequence:

```mermaid
sequenceDiagram
    participant Spring as Spring Application
    participant Handler as Shutdown Handler
    participant Allocator as InMemoryCapacityAllocator
    participant Store as InMemoryLeaseStore
    participant Redis as RedisLeaseCoordinator

    Spring->>Handler: ContextClosedEvent
    Handler->>Allocator: releaseAll()
    Allocator->>Allocator: Acquire lifecycle lock
    Allocator->>Allocator: Mark allocator as shutting down
    Allocator->>Store: Read locally tracked leases

    loop Each locally tracked lease
        Allocator->>Redis: releaseLease(lease)
        alt Release succeeds
            Redis-->>Allocator: Success
            Allocator->>Store: Remove local lease
        else Release fails
            Redis-->>Allocator: Failure
            Note over Allocator,Store: Retain local lease entry
        end
    end

    Allocator-->>Handler: Shutdown processing completed
```

### Step 1: Application context closes

Spring publishes a `ContextClosedEvent` when the application context is closed.

The shutdown handler receives this event.

### Step 2: Allocator begins shutdown

The handler calls `releaseAll()` on the capacity allocator.

The allocator acquires its lifecycle lock and marks itself as shutting down.

This prevents new allocation attempts from proceeding through the allocator while shutdown is being processed.

### Step 3: Read locally tracked leases

The allocator obtains the leases tracked by its local `InMemoryLeaseStore`.

The store uses an in-memory concurrent map to maintain lease information for the gateway.

### Step 4: Release leases through Redis

For each locally tracked lease belonging to the current node, the allocator calls the lease coordinator.

The Redis coordinator executes the release Lua script.

On successful release:

- The Redis lease record is deleted.
- The lease is removed from the expiry registry.
- Unused capacity is returned to the global capacity key when that key exists.
- The local lease entry is removed.

### Step 5: Handle unsuccessful releases

If a release fails, the allocator retains the corresponding local lease entry.

The shutdown handler catches runtime exceptions and logs the failure.

This is important because a shutdown callback cannot guarantee that Redis will always be reachable.

## 4. What happens to unused capacity?

Suppose a gateway has acquired a lease with:

```text
Allocated capacity: 10
Consumed capacity:   4
Remaining capacity:  6
```

When the lease is successfully released, the unused capacity is returned to the global pool.

```mermaid id="g8j3o1"
flowchart LR
    A["Lease: 10 units"] --> B["4 units consumed"]
    B --> C["6 units remaining"]
    C --> D["Release lease"]
    D --> E["Return 6 units to global capacity"]
```

The consumed capacity is not returned. Only the remaining capacity is reclaimed.

This allows other gateways to acquire the capacity that is no longer needed by the shutting-down instance.

## 5. What if graceful shutdown fails?

Graceful shutdown is best-effort behavior. It depends on the application being able to execute its shutdown logic and communicate with Redis.

Consider these scenarios:

| Scenario | Expected behavior |
|---|---|
| Application context closes and Redis is available | The allocator attempts to release tracked leases |
| Redis release succeeds | Lease is removed from Redis and local tracking |
| Redis release fails | The local entry is retained during release processing and the failure is logged |
| Gateway terminates unexpectedly | The shutdown callback may not execute |
| Lease expires without explicit release | A later lease acquisition can reclaim its unused capacity |

### Abrupt process termination

A forced process termination may prevent Spring from publishing the context-closed event.

In that case, the gateway cannot rely on `releaseAll()` to return its unused capacity.

The lease expiration mechanism provides a recovery path.

During a subsequent acquisition, the Redis Lua script identifies expired leases, returns their unused capacity to the global pool, and removes their records.

Remember that expiration reclamation is acquisition-triggered. The project does not currently use a dedicated background expiration worker.

## 6. Shutdown and lease expiration are different mechanisms

These mechanisms solve related but different problems.

| Graceful shutdown | Lease expiration |
|---|---|
| Explicit release attempt | Time-based validity |
| Triggered by application context closure | Triggered when lease expiration time is reached |
| Attempts to return unused capacity immediately | Reclaims unused capacity during a later acquisition |
| Depends on shutdown execution and Redis availability | Provides recovery after a lease becomes expired |

Both mechanisms are important.

Graceful shutdown provides faster capacity recovery during normal deployments. Lease expiration provides a recovery path when explicit release does not happen.

## 7. Operational considerations

### Rolling deployments

During a rolling deployment, an instance should be removed from incoming traffic before it is terminated.

A sensible operational sequence is:

1. Stop routing new traffic to the gateway.
2. Allow in-flight requests to finish according to the deployment platform's drain policy.
3. Initiate normal application shutdown.
4. Allow the application shutdown handler to attempt lease release.
5. Verify the remaining gateway instances are healthy.

The load balancer or deployment platform must handle traffic draining. The application's lease-release handler does not itself implement load-balancer deregistration.

### Container shutdown

For Docker-based deployments, use a normal container stop operation rather than immediately killing the process:

```powershell
docker compose stop gateway-2
```

Inspect the container logs:

```powershell
docker compose logs --tail=100 gateway-2
```

The logs can help determine whether the application reached its shutdown handling path and whether release failures were reported.

The exact time available for shutdown depends on the container runtime's stop timeout and the deployment configuration.

### Redis availability

Redis is required for distributed lease release.

If Redis becomes unavailable during shutdown, the application may be unable to return unused capacity explicitly.

Monitor Redis connectivity and application logs during deployments.

## 8. Important implementation limitations

The current implementation has several characteristics worth understanding:

- Lease state is tracked locally by `InMemoryLeaseStore`.
- The allocator releases locally tracked leases during shutdown.
- The shutdown handler responds to `ContextClosedEvent`.
- Redis release is performed through `RedisLeaseCoordinator`.
- The allocator does not implement an automatic scheduled lease-renewal mechanism.
- Expired lease reclamation occurs during subsequent acquisition, not through a background worker.
- Graceful shutdown does not guarantee release after forced termination or Redis failure.

These details should be considered when designing deployment timeouts, health checks, and recovery procedures.

## 9. Shutdown verification checklist

Use this checklist when validating graceful shutdown behavior:

- [ ] Start the Redis service.
- [ ] Start a gateway instance.
- [ ] Confirm that the gateway can acquire a lease.
- [ ] Generate traffic that leaves unused lease capacity.
- [ ] Stop the gateway normally.
- [ ] Inspect application logs for shutdown processing.
- [ ] Verify that successfully released lease records are removed.
- [ ] Verify that unused capacity is returned to the global pool.
- [ ] Test the behavior when Redis is unavailable during release.
- [ ] Test recovery through lease expiration after an unsuccessful or skipped release.

Do not treat a successful container stop as proof that every lease was released. Verify the Redis state and application logs as well.

## 10. Related documentation

- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Redis Operations](redis-operations.md)
- [Deployment](../guides/deployment.md)
- [Troubleshooting](../guides/troubleshooting.md)
- [Production Checklist](production-checklist.md)