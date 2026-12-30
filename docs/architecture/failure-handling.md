# Failure Handling

The library supports local in-memory and Redis-backed coordination. Failure behavior depends on which implementation is configured and which operation is being performed.

This guide describes behavior implemented by the v2 modules. It does not assume that a consuming application has a load balancer, Actuator, retry framework, or a particular deployment platform.

## 1. Failure-handling principles

- Local in-memory state belongs to one application process. It is not shared between replicas and is lost when that process stops.
- Redis-backed coordination requires a working Redis connection for distributed lease and token-bucket operations.
- A normal capacity rejection is different from an infrastructure error. An unavailable or exhausted capacity result should not be treated as proof that Redis is healthy.
- The library provides traffic-control decisions and coordination primitives. The consuming application decides how to map those outcomes and infrastructure errors to HTTP responses.

## 2. Local in-memory coordination

The base starter configures in-memory implementations when the application has not supplied matching beans.

The in-memory lease coordinator keeps available capacity and active leases in process-local maps. The in-memory quota and token-bucket coordinators also keep their state in the application process.

Consequences:

- Multiple application replicas do not share one global capacity pool when using only in-memory coordination.
- Restarting an instance loses its in-memory quota, lease, and token-bucket state.
- A process crash cannot run application-level cleanup. Any state held only by that process disappears with it.

Use the Redis starter when multiple application instances must coordinate against shared capacity or shared token-bucket state.

## 3. Redis unavailability

The Redis module uses Spring Data Redis through `StringRedisTemplate`. Redis is required for Redis-backed operations such as:

- Distributed lease acquisition, consumption, renewal, release, and expired-lease recovery.
- Redis-backed token-bucket consumption.
- Redis policy reads and writes.
- Publishing and receiving policy-change notifications.

If Redis is unavailable, operations that need Redis can fail with an exception from the Redis client or the operation. The library does not transparently replace a failed Redis-backed coordinator with independent per-instance coordination. Such a fallback could allow separate instances to allocate the same shared capacity independently.

A local in-memory algorithm may still be available in an application, but that does not mean Redis-backed global coordination can continue. Treat the failure according to the operation that failed.

### Recovery checklist

1. Check Redis availability and connectivity from the application environment.
2. Check application logs for the failing Redis operation and its underlying exception.
3. Verify that the Redis connection configuration and credentials are correct.
4. After connectivity is restored, verify that the application can perform the required Redis operations.
5. Re-test traffic evaluation and policy access before considering the incident resolved.

Redis replication, failover, persistence, and backup recovery are responsibilities of the Redis deployment. The library does not itself provide Redis high availability.

## 4. Failure strategy property

The Redis auto-configuration exposes the property:

```properties
traffic-control.failure-handling.redis-strategy=FAIL_CLOSED
```

The declared values are `FAIL_OPEN` and `FAIL_CLOSED`; the configured default is `FAIL_CLOSED`.

**Important implementation limitation:** the current v2 Redis auto-configuration binds this property, but the Redis coordinator and traffic-decision path do not currently use it to implement an automatic fail-open or fail-closed fallback when a Redis operation throws. Do not rely on changing this property to convert Redis exceptions into a traffic decision. Handle infrastructure exceptions explicitly in the consuming application until runtime strategy handling is implemented.

## 5. Lease acquisition and consumption

Redis lease operations use Lua scripts to perform related state changes atomically on Redis.

### Acquisition

A lease acquisition can return an unsuccessful result when, for example:

- The global capacity entry has not been registered.
- The requested capacity or lease duration is invalid.
- The available capacity is insufficient.

An unsuccessful acquisition is not the same as a Redis connection or command failure. Redis infrastructure errors can surface as exceptions rather than an ordinary empty acquisition result.

### Consumption

The Redis consumption script validates the lease, its owner, its expiry, and its remaining capacity before consuming. Its documented negative results are:

| Result | Meaning |
|---:|---|
| `-1` | Lease does not exist |
| `-2` | Lease belongs to another node |
| `-3` | Lease has expired |
| `-4` | Invalid request or insufficient remaining capacity |

When consumption fails, the allocator can remove the local lease entry and attempt to release the distributed lease. A release may not recover capacity if the lease has already expired or disappeared.

Do not conflate these expected lease-state results with Redis transport or command exceptions.

## 6. Lease expiration and capacity recovery

A lease has an expiry timestamp. Redis scripts use Redis server time when creating, validating, and renewing leases, so instances use a shared time source for these checks.

Expired leases are reclaimed during a later acquisition or through the explicit expired-lease recovery operation. The acquisition script checks the expiry registry, returns unused capacity from expired leases to the global pool, and then evaluates the new request.

This means reclamation is not dependent on the crashed application instance executing a shutdown callback. It also means the documented acquisition path performs reclamation when a later acquisition occurs; do not assume a continuously running background expiration worker.

## 7. Policy cache and invalidation

The Redis policy store maintains a process-local cache with a 30-second time-to-live. Policy writes through the store clear its local cache.

The Redis auto-configuration also wires a Pub/Sub publisher and subscriber. A received policy-change event clears the subscriber instance's local policy cache.

Pub/Sub notifications are transient messages, not a durable event log. If an instance is disconnected when a notification is published, it may not receive that invalidation. The local cache TTL bounds how long an old cached entry can remain before it expires, assuming subsequent reads go through the cache.

For operationally sensitive policy changes, account for this cache behavior and verify that all application instances observe the intended policy.

## 8. Application-level handling

The library does not prescribe one HTTP response for every failure. A consuming application should distinguish at least:

- A traffic decision that is explicitly rejected by policy or capacity.
- An unsuccessful lease acquisition or consumption result.
- An infrastructure exception from Redis or another dependency.

Choose the HTTP status, response body, logging level, and retry behavior in the application according to its API contract and risk tolerance. Avoid retrying every failure blindly; retries can increase load during a Redis incident and should be bounded and designed for the operation.

## 9. Production recommendations

The following are operational recommendations, not additional guarantees provided by the library:

- Use a managed or self-operated Redis topology with an appropriate availability and recovery design.
- Configure Redis authentication, network access controls, and TLS where supported by the deployment.
- Set connection and command timeouts appropriate to the application's latency budget.
- Monitor Redis connectivity, command latency, application errors, lease acquisition failures, and traffic rejection rates.
- Test Redis interruption and recovery in a controlled environment.
- Decide explicitly how the application should respond when Redis-backed coordination is unavailable.
- Validate policy propagation behavior across multiple application instances.

## 10. Related documentation

- [Architecture Overview](overview.md)
- [Architecture Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Getting Started: Configuration](../getting-started/configuration.md)
- [Monitoring](../guides/monitoring.md)
