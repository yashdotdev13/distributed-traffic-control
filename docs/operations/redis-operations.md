# Redis Operations

Redis is the shared coordination layer in Distributed Traffic Control.

The application uses Redis to maintain distributed policy state, global capacity, lease information, and token-bucket state across gateway instances.

This guide explains the Redis data model, operational lifecycle, initialization, diagnostics, and important limitations of the current implementation.

## 1. Redis architecture

Multiple gateway instances communicate with the same Redis deployment.

```mermaid
flowchart TB
    G1["Gateway 1"]
    G2["Gateway 2"]
    G3["Gateway 3"]

    Redis[("Shared Redis")]

    G1 <--> Redis
    G2 <--> Redis
    G3 <--> Redis

    Redis --> P["Policy State"]
    Redis --> C["Global Capacity"]
    Redis --> L["Distributed Leases"]
    Redis --> T["Token Bucket State"]
```

Redis provides shared state so that gateway instances can coordinate decisions without relying exclusively on their individual in-memory state.

The implementation uses Spring Data Redis through `StringRedisTemplate` and executes Lua scripts for atomic coordination operations.

## 2. Redis configuration

The application configures Redis through Spring Boot properties:

```properties
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}

traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
```

For local execution:

```text
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_KEY_NAMESPACE=traffic-control
```

For Docker Compose, the gateway uses the Redis service hostname:

```text
REDIS_HOST=redis
REDIS_PORT=6379
REDIS_KEY_NAMESPACE=traffic-control
```

The namespace helps organize application keys and avoid collisions with unrelated applications sharing a Redis database.

## 3. Redis key organization

The application uses `RedisKeyBuilder` to construct keys for policy, quota, and lease state.

The configured namespace defaults to:

```text
traffic-control
```

### Key structure

| Data | Key structure |
|---|---|
| Default policy | `{namespace}:policies:default` |
| Resource policy | `{namespace}:policies:resource:{encoded-resource}` |
| Subject policy | `{namespace}:policies:subject:{encoded-type}:{encoded-subject}:{encoded-resource}` |
| Resource index | `{namespace}:policies:resources` |
| Global capacity | `{namespace}:quota:{policyId}:{resource}` |
| Lease registry | `{global-capacity-key}:leases` |
| Individual lease | `{namespace}:lease:{leaseId}` |
| Token bucket | `{namespace}:token-bucket:{policyId}:{resource}` |

Resource and subject components used in policy keys are Base64 URL encoded without padding.

This avoids placing arbitrary raw resource and subject values directly into those key components.

### Example key layout

With the default namespace:

```text
traffic-control:policies:default

traffic-control:policies:resource:<encoded-resource>

traffic-control:policies:subject:<encoded-type>:<encoded-subject>:<encoded-resource>

traffic-control:quota:<policy-id>:<resource>

traffic-control:quota:<policy-id>:<resource>:leases

traffic-control:lease:<lease-id>
```

The examples describe the key structure. Actual values depend on the policy, resource, subject, and generated lease ID.

### Important token-bucket namespace limitation

There is an implementation inconsistency worth knowing.

`RedisKeyBuilder` provides a namespace-aware token-bucket key method. However, `RedisLeaseCoordinator` currently constructs token-bucket keys using this hardcoded prefix:

```java
private static final String TOKEN_BUCKET_KEY_PREFIX =
        "traffic-control:token-bucket:";
```

Therefore, the configured `REDIS_KEY_NAMESPACE` is not currently applied to token-bucket keys.

The token-bucket implementation and the key builder should be reconciled before relying on custom namespaces.

## 4. Global capacity registration

Global capacity represents the shared capacity available for a policy and resource.

The application initializes default global capacity during startup using:

```text
GlobalCapacityBootstrap
```

The bootstrap component:

1. Obtains the default traffic policy.
2. Builds a global capacity key for the default policy and `/api/orders`.
3. Registers the policy's configured capacity through `LeaseCoordinator`.
4. Retries registration after runtime failures.
5. Fails application startup if registration does not succeed within the configured attempts.

Default retry configuration:

```properties
allocation.bootstrap.max-attempts=5
allocation.bootstrap.retry-delay-ms=1000
```

The Redis coordinator uses `SET IF ABSENT` for the global capacity key.

This means registering capacity does not overwrite an existing global capacity value.

The token-bucket initialization script also checks whether the bucket already exists before initializing it.

**Operational implication:** Restarting a gateway does not necessarily reset existing global capacity or token-bucket state.

## 5. Distributed lease lifecycle

The Redis coordinator manages shared capacity through distributed leases.

```mermaid
flowchart TD
    A["Global Capacity Registered"] --> B["Gateway Requests Lease"]
    B --> C{"Enough Capacity?"}
    C -->|No| D["Allocation Unavailable"]
    C -->|Yes| E["Create Lease"]
    E --> F["Consume Lease Capacity"]
    F --> G{"Lease Still Valid?"}
    G -->|Yes| H["Continue Consumption"]
    G -->|No| I["Remove Local Lease State"]
    H --> J["Lease Released or Expires"]
    J --> K["Unused Capacity Reclaimed"]
```

### Lease acquisition

A gateway requests a portion of global capacity.

The Redis Lua script:

1. Reads the global capacity value.
2. Finds expired leases in the lease registry.
3. Reclaims unused capacity from expired leases.
4. Deletes expired lease records.
5. Checks whether enough capacity remains.
6. Decrements global capacity.
7. Creates a lease hash.
8. Adds the lease to the expiry registry.

If capacity is insufficient, acquisition returns an unsuccessful result.

### Lease state

The lease hash stores:

| Field | Meaning |
|---|---|
| `nodeId` | Gateway that owns the lease |
| `allocatedCapacity` | Capacity initially assigned |
| `remainingCapacity` | Capacity still available |
| `issuedAt` | Lease creation time |
| `expiresAt` | Lease expiration time |

The lease identifier is generated as a UUID.

### Lease consumption

Consumption validates:

- The lease exists.
- The requesting node owns it.
- The lease has not expired.
- Remaining capacity is available.

The operation decrements remaining capacity atomically.

### Lease renewal

The renewal script validates the lease and its owner, checks that it has not expired, and verifies that the requested extension is positive.

On success, the expiration timestamp is extended and the expiry registry is updated.

The coordinator supports renewal, but this should not be interpreted as proof that the application has an automatic scheduled lease-renewal mechanism.

### Lease release

When a lease is released, Redis:

1. Validates that the lease exists.
2. Deletes the lease record.
3. Removes it from the expiry registry.
4. Returns unused capacity to the global capacity key when that key exists.

This allows unused capacity to become available to other gateway instances.

## 6. Expired lease reclamation

The application uses a Redis sorted set as an expiry registry.

The registry stores lease keys ordered by their expiration timestamps.

During a subsequent lease acquisition, the Lua script checks for entries whose expiration time is less than or equal to the current time.

For each expired lease, it:

- Reads its remaining capacity.
- Returns unused capacity to the global pool.
- Deletes the lease hash.
- Removes the lease from the expiry registry.

### No dedicated expiration worker

The current implementation performs expiration cleanup during lease acquisition.

It does not use a separate scheduled background worker for this reclamation.

Consequently, an expired lease may remain in Redis until a later acquisition triggers cleanup.

This is an important operational distinction between a lease's logical expiration and physical removal of its Redis records.

## 7. Distributed token bucket

The project also implements a Redis-backed distributed token bucket.

The token-bucket state is stored in a Redis hash with these fields:

| Field | Meaning |
|---|---|
| `tokens` | Current available token count |
| `lastRefillMillis` | Timestamp of the last refill calculation |

The Lua script performs the following operations:

1. Reads the Redis server time using `TIME`.
2. Reads the current token count and refill timestamp.
3. Initializes missing state with full capacity.
4. Calculates elapsed time.
5. Refills tokens proportionally to the configured refill rate.
6. Caps the token count at the configured capacity.
7. Rejects consumption when fewer than one token is available.
8. Otherwise consumes one token and stores the updated state.

Using Redis server time ensures that gateways use a shared clock for token-bucket calculations.

The token-bucket observation is:

```text
redis.token-bucket.consume
```

## 8. Why Lua scripts are used

Several Redis operations involve multiple dependent reads and writes.

For example, lease acquisition must check available global capacity, reclaim expired leases, decrement capacity, create a lease, and update the expiry registry.

Performing these operations as separate client-side commands could allow concurrent gateways to observe intermediate state and make conflicting decisions.

The implementation uses Redis Lua scripts to execute these related operations atomically on Redis.

Important scripts include:

| Operation | Purpose |
|---|---|
| Token-bucket consume | Refill and consume a token |
| Token-bucket initialize | Initialize missing bucket state |
| Lease acquisition | Reclaim expired leases and allocate capacity |
| Lease consumption | Validate ownership and decrement remaining capacity |
| Lease renewal | Extend a valid lease |
| Lease release | Delete a lease and return unused capacity |

Atomic execution protects the consistency of each scripted operation against interleaving commands from other clients.

It does not by itself guarantee availability if Redis is unavailable.

## 9. Local Redis operations

The Docker Compose environment exposes Redis on host port `6379`.

### Start Redis

```powershell
docker compose up -d redis
```

### Check container status

```powershell
docker compose ps redis
```

### Ping Redis

```powershell
docker compose exec redis redis-cli ping
```

Expected output:

```text
PONG
```

### Open the Redis CLI

```powershell
docker compose exec redis redis-cli
```

### Inspect application keys

List keys matching the application's default namespace:

```redis
SCAN 0 MATCH traffic-control:* COUNT 100
```

`SCAN` is preferable to `KEYS` for routine inspection because it iterates through the keyspace instead of requiring one potentially expensive full key listing.

### Inspect a key's type

```redis
TYPE traffic-control:policies:default
```

### Read a string value

```redis
GET <global-capacity-key>
```

### Inspect a hash

```redis
HGETALL <lease-key>
```

### Inspect the expiry registry

```redis
ZRANGE <lease-registry-key> 0 -1 WITHSCORES
```

Replace placeholders with actual keys from the running environment.

Do not assume every example key exists before the corresponding application operation has executed.

## 10. Redis operational diagnostics

### Redis is unavailable

Check:

```powershell
docker compose ps redis
docker compose logs --tail=100 redis
docker compose exec redis redis-cli ping
```

Then verify the gateway configuration:

```text
REDIS_HOST
REDIS_PORT
```

If running the application inside Docker Compose, use the service hostname `redis`, not `localhost`.

### Global capacity is missing

Investigate:

1. Whether the application completed startup.
2. Whether `GlobalCapacityBootstrap` registered the default capacity.
3. Whether Redis was available during bootstrap.
4. Whether the expected policy and resource were used.
5. Whether the global capacity key was inspected under the configured namespace.

### Lease capacity appears unavailable

Investigate:

- The global capacity value.
- Active lease records.
- Remaining capacity in each lease.
- Lease expiration timestamps.
- Expired entries awaiting acquisition-triggered cleanup.
- Whether another gateway owns the lease.

### Token-bucket state is unexpected

Inspect the token-bucket hash:

```redis
HGETALL <token-bucket-key>
```

Check the stored token count and refill timestamp.

Also account for the hardcoded token-bucket prefix described in the key organization section.

## 11. Redis data safety

Redis contains coordination state used by active gateway instances.

Avoid deleting application keys while gateways are running unless you understand the consequences.

For example, deleting global capacity or lease records can disrupt allocation and consumption behavior.

Before performing maintenance:

1. Understand which gateways are using the Redis instance.
2. Determine whether active leases exist.
3. Plan a controlled maintenance window.
4. Preserve data if the environment requires recovery.
5. Verify application health after maintenance.

For local development, removing Redis data may be acceptable when intentionally resetting the test environment.

For production, use a documented backup, restore, and recovery procedure.

## 12. Availability and production considerations

The validated AWS environment used a single-node ElastiCache Redis OSS 7.1 deployment.

That configuration demonstrates shared coordination across multiple gateway instances, but it does not provide Redis high availability.

For production workloads, evaluate:

- Replication and automatic failover.
- Multi-AZ deployment.
- Redis authentication and access controls.
- TLS for connections.
- Encryption at rest.
- Backup and restore procedures.
- Monitoring and alerting.
- Capacity planning and memory limits.
- Recovery behavior during Redis outages.

A gateway failure experiment does not prove Redis failure recovery.

Redis remains a critical dependency for the distributed coordination paths.

## 13. Related documentation

- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Monitoring](../guides/monitoring.md)
- [Troubleshooting](../guides/troubleshooting.md)
- [Graceful Shutdown](graceful-shutdown.md)
- [Production Checklist](production-checklist.md)