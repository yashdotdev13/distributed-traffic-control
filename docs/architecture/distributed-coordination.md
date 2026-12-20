# Distributed Coordination

## Overview

Distributed Traffic Control runs multiple gateway instances that must coordinate traffic decisions against shared capacity.

A gateway cannot rely only on its local memory to enforce a global limit. Each instance has its own process memory, so independent counters can allow the combined traffic across all gateways to exceed the intended limit.

Redis provides the shared coordination layer.

The application implements two Redis-backed coordination mechanisms:

1. **Lease-based capacity allocation** — gateways reserve portions of a shared global capacity pool and consume their allocated capacity.
2. **Distributed token bucket** — gateways atomically consume tokens from a shared Redis bucket.

Both mechanisms use Redis Lua scripts for critical state transitions. This allows related Redis reads and writes to execute atomically rather than exposing intermediate states to concurrent gateway instances.

## Why distributed coordination is necessary

Consider three gateway instances sharing a global capacity of 100 requests.

If each gateway independently maintains its own counter, each process can make decisions without knowing what the other gateways have consumed. The combined number of accepted requests can exceed the intended global limit.

A shared Redis state provides a common coordination point:

```mermaid
flowchart TB
    G1["Gateway 1"]
    G2["Gateway 2"]
    G3["Gateway 3"]

    R[("Redis<br/>Shared coordination state")]

    G1 --> R
    G2 --> R
    G3 --> R
```

All gateway instances coordinate against the same Redis-backed state instead of treating their local memory as the global source of truth.

## Coordination models

### Lease-based capacity allocation

The lease-based model divides a shared global capacity pool into smaller allocations.

A gateway requests a lease for a particular policy and resource. Redis atomically reserves the requested capacity and creates a lease associated with the requesting node.

The gateway can then consume capacity from that lease without requesting a new global allocation for every request.

For example, consider a global capacity of 100 units:

| Operation | Global available capacity |
|---|---:|
| Initial capacity | 100 |
| Gateway 1 acquires 10 | 90 |
| Gateway 2 acquires 10 | 80 |
| Gateway 3 acquires 10 | 70 |
| Gateway 1 consumes 1 | 70 |
| Gateway 1 releases with 6 unused | 76 |

The example assumes Gateway 1 consumed four units from its ten-unit lease before releasing it.

The important distinction is that acquiring a lease reserves capacity from the global pool. Consuming from that lease reduces the lease's remaining capacity, not the global pool a second time.

### Distributed token bucket

The distributed token-bucket model stores the bucket state in Redis.

Instead of allocating a lease to each gateway, each gateway executes the token-bucket Lua script against the same Redis key.

The script:

1. Reads the configured capacity and refill rate.
2. Obtains the current time from Redis using `TIME`.
3. Reads the existing token count and last refill timestamp.
4. Calculates tokens accumulated since the previous refill.
5. Caps the token count at the configured capacity.
6. Rejects the request if fewer than one token is available.
7. Otherwise consumes one token and stores the updated state.

Using Redis server time means all gateway instances calculate refill intervals against the same clock.

## Redis key model

The `RedisKeyBuilder` class centralizes the construction of Redis keys and supports a configurable namespace.

The default namespace is `traffic-control`.

### Global capacity key

The global capacity key is constructed as:

```text
{namespace}:quota:{policyId}:{resource}
```

Example:

```text
traffic-control:quota:default-policy:/api/orders
```

This key stores the available global capacity as a Redis string.

The `GlobalCapacityKey` record identifies a global capacity pool using two fields:

- `policyId`
- `resource`

It does not include a subject ID. This allows multiple subjects using the same policy and resource to coordinate against the same global capacity pool.

### Lease registry key

Each global capacity pool has a corresponding lease registry:

```text
{globalCapacityKey}:leases
```

Example:

```text
traffic-control:quota:default-policy:/api/orders:leases
```

The registry is a Redis sorted set.

- Each member is a lease Redis key.
- Each score is the lease expiration timestamp in epoch milliseconds.

This structure allows the acquisition script to find expired leases using `ZRANGEBYSCORE`.

### Lease key

Individual leases use:

```text
{namespace}:lease:{leaseId}
```

Example:

```text
traffic-control:lease:8d2f7a5c-example-lease-id
```

A lease is stored as a Redis hash with these fields:

| Field | Purpose |
|---|---|
| `nodeId` | Gateway instance that owns the lease |
| `allocatedCapacity` | Capacity initially reserved |
| `remainingCapacity` | Capacity still available in the lease |
| `issuedAt` | Lease creation timestamp |
| `expiresAt` | Lease expiration timestamp in epoch milliseconds |

### Token-bucket key

The token-bucket key is generated through `RedisKeyBuilder.tokenBucketKey()`, which respects the configured Redis key namespace.

For example, with the default namespace:

```text
traffic-control:token-bucket:default-policy:/api/orders
```

The token-bucket state is stored in a Redis hash:

| Field | Purpose |
|---|---|
| `tokens` | Current available tokens |
| `lastRefillMillis` | Timestamp of the last refill calculation |

**Implementation note:** `RedisKeyBuilder` provides `tokenBucketKey()`, which respects the configured namespace. However, the current `RedisLeaseCoordinator` constructs token-bucket keys using its hardcoded `traffic-control:token-bucket:` prefix instead of calling that method. Consequently, a custom namespace configured through `traffic-control.redis.key-namespace` does not currently change the token-bucket key prefix.

### Policy keys

The same key builder also defines keys for policy storage:

| Key | Purpose |
|---|---|
| `{namespace}:policies:default` | Default policy |
| `{namespace}:policies:resource:{encodedResource}` | Resource-specific policy |
| `{namespace}:policies:subject:{encodedType}:{encodedSubjectId}:{encodedResource}` | Subject-specific policy |
| `{namespace}:policies:resources` | Resource index |

### Policy cache invalidation

Each gateway maintains a local in-memory cache of policies read from Redis. Cache entries have a 30-second TTL.

When a policy changes, the application publishes a `PolicyChangeEvent` through Redis Pub/Sub using the configured policy changes channel.

Every gateway subscribes to this channel through `RedisPolicyChangeSubscriber`. The production `RedisPolicyCacheInvalidationListener` clears the local policy cache when an event is received.

This keeps policy reads consistent across gateway instances without requiring every request to access Redis.

Important behavior:

- Local policy writes invalidate the local cache immediately.
- Remote policy changes invalidate caches through Redis Pub/Sub.
- Cache entries expire after 30 seconds as an additional safeguard.
- Redis Pub/Sub provides event delivery, not durable event storage. Gateways disconnected during publication may not receive the event and can retain cached values until expiration.

The resource and subject components are Base64 URL encoded without padding before being added to the key.

## Global capacity registration

The application registers global capacity during startup through `GlobalCapacityBootstrap`.

The bootstrap component implements Spring Boot's `ApplicationRunner` interface.

Its current behavior is:

1. Obtain the default traffic policy.
2. Construct a `GlobalCapacityKey` using the default policy ID and `/api/orders`.
3. Register the policy's capacity through `LeaseCoordinator`.
4. Retry registration if a runtime exception occurs.
5. Fail application startup if registration does not succeed within the configured attempts.

The default retry configuration is:

| Property | Default |
|---|---:|
| `allocation.bootstrap.max-attempts` | 5 |
| `allocation.bootstrap.retry-delay-ms` | 1000 |

The actual registration uses `RedisLeaseCoordinator.registerCapacity()`.

It calls Redis `SETNX` semantics through Spring Data Redis's `setIfAbsent()` operation. This initializes the global capacity only when the key does not already exist.

The same method also initializes the distributed token bucket using a Lua script. The initialization script checks whether the bucket key already exists before creating its initial state.

This avoids overwriting an existing bucket during repeated registration.

## Lease acquisition

A gateway acquires a lease through:

```java
LeaseCoordinator.acquireLease(
    QuotaKey quotaKey,
    String nodeId,
    long requestedCapacity,
    Duration leaseDuration
);
```

The coordinator derives the corresponding `GlobalCapacityKey` from the policy ID and resource.

It then constructs three Redis keys:

- Global capacity key
- New lease key
- Lease registry key

The acquisition operation is executed by `ACQUIRE_LEASE_SCRIPT`.

### Acquisition algorithm

The Lua script performs the following operations:

1. Reads the available global capacity.
2. Returns without acquiring a lease if the capacity key is missing.
3. Finds expired leases in the sorted-set registry.
4. Reads the remaining capacity from each expired lease.
5. Returns unused capacity to the global pool.
6. Deletes expired lease hashes.
7. Removes expired leases from the registry.
8. Checks whether the requested capacity is available.
9. Decrements global capacity by the requested amount.
10. Creates the new lease hash.
11. Adds the lease to the expiry registry.

The script returns:

| Result | Meaning |
|---:|---|
| `1` | Lease acquired |
| `0` | Capacity is unavailable or not registered |

The Java implementation generates a UUID for the lease ID. Redis server time is used by the acquisition script to determine the lease's issue and expiration timestamps, ensuring that distributed lease timing does not depend on individual gateway clocks.

### Acquisition sequence

```mermaid
sequenceDiagram
    participant G as Gateway
    participant C as RedisLeaseCoordinator
    participant R as Redis

    G->>C: acquireLease(quotaKey, nodeId, capacity, duration)
    C->>C: Generate lease ID and timestamps
    C->>R: Execute ACQUIRE_LEASE_SCRIPT
    R->>R: Read global capacity
    R->>R: Find expired leases
    R->>R: Reclaim unused capacity
    R->>R: Check requested capacity
    alt Capacity available
        R->>R: Decrement global capacity
        R->>R: Create lease hash
        R->>R: Add lease to sorted-set registry
        R-->>C: 1
        C-->>G: Optional containing lease
    else Capacity unavailable
        R-->>C: 0
        C-->>G: Optional.empty()
    end
```

## Lease consumption

After acquiring a lease, the gateway can consume capacity through:

```java
LeaseCoordinator.tryConsume(
    QuotaLease lease,
    String nodeId,
    Instant currentTime
);
```

The `CONSUME_LEASE_SCRIPT` validates the lease before decrementing its remaining capacity.

The script checks:

1. Whether the lease exists.
2. Whether the supplied node ID matches the lease owner.
3. Whether the expiry timestamp is available.
4. Whether the lease has expired.
5. Whether remaining capacity is available.

If all checks pass, the script decrements `remainingCapacity` by one and returns the new remaining capacity.

The script uses these result codes:

| Result | Meaning |
|---:|---|
| `0` or greater | Remaining capacity after successful consumption |
| `-1` | Lease missing |
| `-2` | Wrong owner |
| `-3` | Lease expired |
| `-4` | Lease exhausted |

The Java coordinator translates these results into a `LeaseConsumptionResult`.

The owner check is important: one gateway cannot consume another gateway's lease simply by knowing its lease ID.

## Lease renewal

A lease can be extended through:

```java
LeaseCoordinator.renewLease(
    QuotaLease lease,
    String nodeId,
    Duration extension
);
```

The renewal Lua script checks that:

- The lease exists.
- The supplied node owns it.
- The lease has not expired.
- The extension is positive.

If the checks pass, it calculates:

```text
newExpiresAt = currentExpiresAt + extension
```

It then updates the lease hash and changes the corresponding score in the expiry registry.

The script returns `1` when renewal succeeds and `0` when it is rejected.

Renewal extends the existing expiration timestamp; it does not allocate additional capacity.

## Lease release

A gateway releases a lease through:

```java
LeaseCoordinator.releaseLease(QuotaLease lease);
```

The release Lua script:

1. Checks whether the lease exists.
2. Verifies the owning node ID.
3. Reads the remaining capacity.
4. Deletes the lease hash.
5. Removes the lease from the expiry registry.
6. Returns unused capacity to the global pool, if the global capacity key still exists.

This makes unused reserved capacity available to other gateways earlier than waiting for expiration.

A release operation returns:

| Result | Meaning |
|---:|---|
| `1` | Lease released |
| `0` | Lease does not exist |
| `-1` | Lease owner mismatch |

## Lease expiration and capacity reclamation

A gateway may terminate unexpectedly before releasing its lease.

Without reclamation, the unused portion of that lease could remain unavailable until some recovery mechanism intervenes.

The current implementation handles this during a later lease acquisition.

The acquisition script queries the lease registry for entries whose expiry score is less than or equal to the current timestamp.

For every expired lease, it:

- Reads the remaining capacity.
- Adds unused capacity back to the global pool.
- Deletes the lease hash.
- Removes the lease from the sorted-set registry.

This is **lazy reclamation**: the expired lease is reclaimed when another acquisition executes the script. The implementation does not rely on a separate background expiration worker for this operation.

## Distributed token-bucket execution

The distributed token bucket is implemented by `RedisLeaseCoordinator`, which also implements `DistributedTokenBucket`.

Its public operation is:

```java
DistributedTokenBucket.tryConsume(
    GlobalCapacityKey capacityKey,
    long capacity,
    long refillRate,
    Instant currentTime
);
```

The implementation executes `TOKEN_BUCKET_SCRIPT` against a shared Redis hash.

### Refill calculation

The script obtains the current time from Redis:

```lua
local redisTime = redis.call('TIME')

local now = tonumber(redisTime[1]) * 1000
    + math.floor(tonumber(redisTime[2]) / 1000)
```

It then calculates the refill based on elapsed milliseconds:

```text
elapsed = now - lastRefillMillis

tokens = min(
    capacity,
    tokens + elapsed * refillRate / 1000
)
```

The refill rate is expressed as tokens per second.

For example, with a capacity of 10 and a refill rate of 2 tokens per second, a bucket can accumulate two tokens per second until it reaches its maximum of 10.

### Atomic consumption

After calculating the updated token count, the script checks whether at least one full token is available.

- If fewer than one token is available, it stores the updated state and returns `-1`.
- Otherwise, it subtracts one token, stores the new state, and returns the remaining token count rounded down.

The entire operation runs inside one Lua script. Concurrent gateway instances therefore do not independently read and overwrite the same token-bucket state.

The Java implementation also records an observation named:

```text
redis.token-bucket.consume
```

## Why Lua scripts are used

A distributed coordination operation often involves multiple dependent Redis commands.

For example, acquiring a lease requires reading global capacity, reclaiming expired leases, decrementing the pool, creating a lease, and updating its registry.

If these operations were performed as independent commands, concurrent gateway instances could interleave their operations and observe inconsistent intermediate state.

Redis executes a Lua script atomically with respect to other Redis commands. Other clients do not interleave commands while the script is executing.

This gives the application an atomic boundary around each critical state transition.

**Important:** Atomic script execution does not automatically provide high availability, durability, or protection against every Redis failure scenario. Those concerns depend on Redis deployment and operational configuration.

## Observability

The lease coordinator instruments its major Redis operations through Micrometer observations when an `ObservationRegistry` is configured.

| Operation | Observation name |
|---|---|
| Lease acquisition | `redis.lease.acquire` |
| Lease consumption | `redis.lease.consume` |
| Lease renewal | `redis.lease.renew` |
| Lease release | `redis.lease.release` |
| Token consumption | `redis.token-bucket.consume` |

These observations help trace Redis-backed coordination operations as part of a traffic decision.

See [Monitoring](../guides/monitoring.md) for the tracing and metrics setup.

## Important implementation characteristics

The current implementation has several characteristics worth understanding:

- **Shared state:** Global capacity, leases, and distributed token-bucket state are stored in Redis.
- **Atomic transitions:** Lua scripts protect critical multi-command operations.
- **Lease ownership:** Each lease records its owning gateway node.
- **Capacity recovery:** Unused capacity is returned on release or reclaimed after expiration during a later acquisition.
- **Lazy reclamation:** Expired leases are reclaimed during acquisition rather than by a dedicated background worker.
- **Shared Redis clock:** Redis `TIME` is used for distributed lease timing and token-bucket refill calculations.
- **Configurable key namespace:** `RedisKeyBuilder` centralizes Redis key construction, including token-bucket keys, and respects the configured namespace.
- **Startup dependency:** Global capacity registration must succeed for the bootstrap runner to complete successfully.

## Related documentation

- [Architecture Overview](overview.md)
- [Components](components.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Failure Handling](failure-handling.md)
- [Redis Operations](../operations/redis-operations.md)
- [Configuration](../getting-started/configuration.md)
- [Monitoring](../guides/monitoring.md)