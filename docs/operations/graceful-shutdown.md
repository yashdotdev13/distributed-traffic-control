# Graceful Shutdown

Graceful shutdown can return unused quota capacity before an application instance stops. In the modular v2 library, this is an explicit allocator capability—not an automatically registered Spring shutdown callback.

## 1. What v2 provides

The core module exposes:

```java
public interface CapacityAllocator {
    Optional<QuotaLease> allocate(TrafficPolicy policy, QuotaKey quotaKey);

    LeaseConsumptionResult tryConsume(QuotaLease lease, Instant currentTime);

    void releaseAll();
}
```

The provided `InMemoryCapacityAllocator` implements `releaseAll()`. It is used with either the in-memory coordinator or the Redis-backed coordinator, depending on the application's configured beans.

**Important:** The modular v2 Spring Boot auto-configuration creates a `CapacityAllocator`, but it does not register a `CapacityAllocatorShutdownHandler` or otherwise guarantee that `releaseAll()` is called automatically when the Spring context closes.

The existing `CapacityAllocatorShutdownHandler` is in the legacy application module. It listens for `ContextClosedEvent` and invokes `releaseAll()` there; that legacy component is not part of the modular v2 starter integration.

## 2. What `releaseAll()` does

The v2 allocator performs the following work under its lifecycle lock:

1. Returns immediately if shutdown has already started.
2. Marks the allocator as shutting down.
3. Iterates over leases currently tracked by its local `LeaseStore`.
4. Skips leases whose node ID does not match the allocator's configured node ID.
5. Calls `LeaseCoordinator.releaseLease(...)` for each remaining lease.
6. Removes a local lease entry only when the coordinator confirms successful release.
7. Collects unsuccessful results and runtime exceptions, then throws an `IllegalStateException` with the individual failures attached as suppressed exceptions.

After shutdown begins, new allocation attempts return an empty result, and consumption attempts throw an `IllegalStateException`.

A failed release is not silently treated as successful. The allocator retains the corresponding local entry during the release operation and reports the failure after attempting the tracked leases.

## 3. Redis-backed release behavior

When the allocator uses `RedisLeaseCoordinator`, release is performed by a Redis Lua script.

For a valid lease owned by the requesting node, the script:

- Reads the lease's remaining capacity.
- Deletes the lease hash.
- Removes the lease from its expiry sorted set.
- Returns unused capacity to the global capacity key, if that key exists.

Only unused capacity is returned. Capacity already consumed is not restored.

The Redis operation checks node ownership. A lease that is missing or owned by another node is not treated as a successful release.

## 4. Integrating cleanup with Spring Boot

If an application needs to attempt lease release during normal Spring shutdown, it can register its own lifecycle callback and invoke the injected `CapacityAllocator`.

For example, with Spring's `@PreDestroy`:

```java
import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

@Component
public class TrafficControlShutdown {

    private final CapacityAllocator capacityAllocator;

    public TrafficControlShutdown(CapacityAllocator capacityAllocator) {
        this.capacityAllocator = capacityAllocator;
    }

    @PreDestroy
    public void releaseLeases() {
        capacityAllocator.releaseAll();
    }
}
```

This is an application-owned integration example, not a bean supplied automatically by the v2 starter. The application should decide how to log and handle cleanup failures according to its shutdown policy. If it catches exceptions, it should log them rather than silently ignoring them.

Avoid registering multiple independent callbacks that all invoke `releaseAll()` unless that behavior is intentional. The allocator itself makes repeated calls after shutdown idempotent by returning immediately once shutdown has begun.

## 5. Graceful shutdown versus lease expiration

Graceful release and expiry recovery cover different failure cases.

| Graceful release | Lease expiry and recovery |
|---|---|
| Explicit call to `releaseAll()` | Lease becomes invalid at its expiry time |
| Can return unused capacity immediately | Reclaims unused capacity when recovery runs |
| Requires application shutdown code to execute | Can recover after an instance disappears |
| Redis must be reachable for Redis-backed release | Redis must be reachable for Redis-backed recovery |

The Redis coordinator does not run a dedicated background expiry worker. Expired lease records are reclaimed during a later acquisition or through an explicit `recoverExpiredLeases(...)` call.

If the process is forcibly terminated, the application callback may not run. Expiry and recovery are therefore important safeguards, but reclamation is not necessarily immediate at the instant a lease expires.

## 6. Deployment guidance

For a rolling deployment, use the deployment platform's traffic-draining mechanism before stopping an instance:

1. Stop routing new requests to the instance.
2. Allow in-flight requests to finish according to the platform's drain policy.
3. Stop the application gracefully.
4. Allow application-owned cleanup to invoke `releaseAll()`.
5. Confirm that the remaining instances are healthy.

The allocator does not deregister instances from a load balancer or drain HTTP requests. Those responsibilities belong to the application and deployment platform.

For container deployments, configure a stop timeout long enough for the application to close normally and attempt cleanup. A forced kill can prevent shutdown callbacks from running.

## 7. Verification

A practical verification should cover both successful and unsuccessful cleanup:

- [ ] Start Redis and the consuming Spring Boot application.
- [ ] Ensure the application registers the required global capacity.
- [ ] Exercise the flow that acquires a quota lease and leaves some capacity unused.
- [ ] Trigger normal application shutdown with the cleanup callback enabled.
- [ ] Check application logs for cleanup success or failure.
- [ ] Inspect Redis to confirm that successfully released lease records are deleted.
- [ ] Confirm that unused capacity is returned to the global capacity key.
- [ ] Test shutdown while Redis is unavailable and verify that the failure is visible in logs.
- [ ] Test expiry recovery after a lease is not explicitly released.

A normal process exit alone does not prove that all leases were released. Verify the Redis state when testing the Redis-backed implementation.

## 8. Implementation boundaries

Keep these v2 boundaries in mind:

- `CapacityAllocator.releaseAll()` is provided by the core API.
- `InMemoryCapacityAllocator` tracks active leases through its injected local `LeaseStore`.
- Redis-backed release is delegated to `RedisLeaseCoordinator` when that coordinator is configured.
- The v2 starter does not automatically register a Spring shutdown listener for the allocator.
- Lease renewal is supported by the coordinator contract, but the allocator does not automatically schedule renewals.
- Expired Redis leases are reclaimed during acquisition or explicit recovery, not by a dedicated background worker.

## Related documentation

- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Redis Operations](redis-operations.md)
- [Production Checklist](production-checklist.md)
