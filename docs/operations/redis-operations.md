# Redis Operations

The Redis module provides shared coordination for applications that use the Redis-backed starter. It stores policy data, global quota capacity, lease records, lease-expiry indexes, and distributed token-bucket state.

Redis is optional: applications using only the base starter use the local in-memory implementations instead.

## 1. Redis architecture

When multiple application instances use the Redis starter and connect to the same Redis deployment, they share the Redis-backed coordination state.

```mermaid
flowchart TB
    A["Spring Boot application instance A"]
    B["Spring Boot application instance B"]
    C["Spring Boot application instance C"]
    R[("Shared Redis")]
    A <--> R
    B <--> R
    C <--> R
    R --> P["Policy data"]
    R --> Q["Global capacity"]
    R --> L["Lease records and expiry registry"]
    R --> T["Token-bucket state"]
```

The Redis implementation uses Spring Data Redis through `StringRedisTemplate`. Multi-step coordination operations use Lua scripts so the related Redis reads and writes execute atomically.

## 2. Configure the Redis connection

The Redis starter uses Spring Boot's Redis connection configuration. For a local Redis server:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
traffic-control.redis.key-namespace=traffic-control
```

For an application running in the same Docker Compose network as a Redis service, use the service hostname:

```properties
spring.data.redis.host=redis
spring.data.redis.port=6379
traffic-control.redis.key-namespace=traffic-control
```

The Redis key namespace is a project property. It defaults to `traffic-control` and is used by `RedisKeyBuilder` to prefix application keys. Choose a distinct namespace when multiple applications share a Redis database.

The allocation properties are separate from Redis connection settings:

```properties
allocation.node-id=local-node
allocation.lease-duration=30s
allocation.lease-capacity=10
```

Use a unique, stable node ID for each running application instance when using distributed leases. The values above show the defaults, not necessarily suitable production values.

## 3. Redis key organization

`RedisKeyBuilder` creates namespaced keys. The default namespace is `traffic-control`.

| Data | Key structure |
|---|---|
| Default policy | `{namespace}:policies:default` |
| Resource policy | `{namespace}:policies:resource:{encoded-resource}` |
| Subject policy | `{namespace}:policies:subject:{encoded-type}:{encoded-subject}:{encoded-resource}` |
| Resource index | `{namespace}:policies:resources` |
| Global policy | `{namespace}:policies:global` |
| Tenant policy | `{namespace}:policies:tenant:{encoded-tenant}` |
| User policy | `{namespace}:policies:user:{encoded-user}` |
| Scoped resource policy | `{namespace}:policies:scoped-resource:{encoded-resource}` |
| Global capacity | `{namespace}:quota:{policyId}:{resource}` |
| Lease registry | `{global-capacity-key}:leases` |
| Individual lease | `{namespace}:lease:{leaseId}` |
| Token bucket | `{namespace}:token-bucket:{policyId}:{resource}` |
| Policy change channel | `{namespace}:policies:changes` |

Resource and subject components used in policy keys are Base64 URL encoded without padding. The policy ID and resource components used by the global capacity and token-bucket keys are appended directly by the key builder.

Example with the default namespace:

```text
traffic-control:policies:default
traffic-control:policies:resource:<encoded-resource>
traffic-control:policies:subject:<encoded-type>:<encoded-subject>:<encoded-resource>
traffic-control:quota:<policy-id>:<resource>
traffic-control:quota:<policy-id>:<resource>:leases
traffic-control:lease:<lease-id>
traffic-control:token-bucket:<policy-id>:<resource>
```

The actual key values depend on the policy, resource, subject, and generated lease ID.

## 4. Policy storage and cache

`RedisPolicyStore` stores serialized policies in Redis and implements both `PolicyStore` and `PolicyProvider`.

The store supports the default policy, resource policies, subject/resource policies, and hierarchical policy scopes (global, tenant, user, and scoped resource). It uses Redis sets to maintain the resource-policy index.

Policy reads use a process-local cache:
- Cache entries have a 30-second time-to-live.
- The maximum configured cache size is 10,000 entries.
- Local writes clear the local cache.
- The Redis policy store also exposes `clearCache()` for explicit local invalidation.

A local cache clear does not, by itself, clear caches in other application instances. Do not assume immediate cross-instance cache invalidation unless the application has separately configured and verified the relevant invalidation mechanism.

## 5. Global capacity and lease operations

Global capacity is registered through the `LeaseCoordinator` contract. The Redis implementation initializes the global capacity key with `SET IF ABSENT`, so registering capacity does not overwrite a value that already exists.

The Redis lease-acquisition script performs these operations atomically:

1. Reads the global capacity.
2. Finds expired leases in the expiry registry.
3. Returns their unused capacity to the global pool and removes expired lease records.
4. Checks whether enough capacity remains.
5. Decrements the available global capacity.
6. Creates the lease hash and adds it to the expiry registry.

A lease hash contains the node owner, allocated capacity, remaining capacity, issue time, and expiry time.

Consumption validates lease existence, node ownership, expiry, and remaining capacity before decrementing it. Release deletes the lease and returns unused capacity to the global capacity key when that key exists. Renewal extends the expiry timestamp and updates the sorted-set expiry registry.

These lease operations are described in more detail in [Lease Lifecycle](../architecture/lease-lifecycle.md).

### Capacity initialization is application-specific

The Redis module exposes capacity registration through `LeaseCoordinator.registerCapacity(...)`. Do not assume that adding the Redis starter automatically initializes every policy/resource capacity pair. The consuming application must ensure that the capacity required by its configured coordination flow is registered.

The older `GlobalCapacityBootstrap` class belongs to the legacy application module; it is not a general guarantee provided by the modular v2 Redis starter.

## 6. Expired lease recovery

Lease expiry is tracked in a Redis sorted set. The score for each lease entry is its expiry timestamp.

The Redis implementation supports explicit recovery through:

```java
int recoverExpiredLeases(GlobalCapacityKey capacityKey);
```

It also reclaims expired entries during a subsequent lease acquisition. For each expired lease, the recovery script reads the remaining capacity, returns unused capacity to the global pool when the global capacity key exists, deletes the lease record, and removes the registry entry.

There is no dedicated background expiry worker in the Redis coordinator. An expired lease can therefore remain physically present in Redis until a later acquisition or an explicit recovery call processes it.

## 7. Distributed token bucket

The Redis coordinator also implements the distributed token-bucket operation. Its state is stored in a Redis hash:

| Field | Meaning |
|---|---|
| `tokens` | Current available token count |
| `lastRefillMillis` | Timestamp used for the last refill calculation |

The Lua script:
1. Reads Redis server time using `TIME`.
2. Reads the token count and last-refill timestamp.
3. Initializes missing state with the configured capacity.
4. Calculates elapsed time and replenishes tokens according to the refill rate.
5. Caps tokens at the configured capacity.
6. Rejects the request if fewer than one token is available; otherwise consumes one token and stores the updated state.

Using Redis server time gives the distributed operation a shared time reference across application instances.

The observation name used for this operation is `redis.token-bucket.consume`.

## 8. Why Lua scripts are used

Lease acquisition, consumption, renewal, release, and token-bucket consumption each involve multiple dependent Redis operations.

If the application performed these steps as separate client-side commands, concurrent instances could interleave operations and observe or create inconsistent intermediate state. Lua scripts execute each related operation atomically on Redis.

Atomic execution protects the consistency of an individual scripted operation. It does not make Redis highly available and does not provide a fallback when Redis is unavailable.

## 9. Local Redis checks

For local development, start Redis using your chosen local installation or container setup. If you use this repository's Docker Compose Redis service, the following commands are available:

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

Use `SCAN` to iterate through keys in the default namespace:

```redis
SCAN 0 MATCH traffic-control:* COUNT 100
```

`SCAN` is preferable to `KEYS` for routine inspection because it iterates through the keyspace rather than requesting one potentially expensive full listing.

Inspect a key's type:

```redis
TYPE <key>
```

Read a global capacity value:

```redis
GET <global-capacity-key>
```

Inspect a lease hash:

```redis
HGETALL <lease-key>
```

Inspect a lease expiry registry:

```redis
ZRANGE <lease-registry-key> 0 -1 WITHSCORES
```

Inspect a token-bucket hash:

```redis
HGETALL <token-bucket-key>
```

Replace placeholders with keys from the running environment. A key may not exist until the corresponding policy or coordination operation has run.

## 10. Troubleshooting

### Redis is unavailable

Check the Redis process/container and test connectivity:

```powershell
docker compose ps redis
docker compose logs --tail=100 redis
docker compose exec redis redis-cli ping
```

Then verify the Spring Boot connection settings:

```properties
spring.data.redis.host=...
spring.data.redis.port=...
```

When the application runs inside Docker Compose, use the Redis service hostname rather than `localhost`.

### Global capacity is missing

Check:
1. Whether the application or integration code registered capacity for the expected policy and resource.
2. Whether the Redis connection is healthy.
3. Whether the expected key namespace is being used.
4. Whether the policy ID and resource used to construct the key match the registration call.

Do not rely on the legacy application's `GlobalCapacityBootstrap` as evidence that a v2 consumer automatically registers capacity.

### Lease capacity appears unavailable

Inspect:
- The global capacity value.
- Active lease records and their remaining capacity.
- Lease expiry timestamps and the expiry registry.
- Whether another node owns the lease.
- Whether expired entries are awaiting acquisition-triggered or explicit recovery.

### Token-bucket state is unexpected

Inspect the token-bucket hash and check its `tokens` and `lastRefillMillis` fields. Also verify the policy capacity, refill rate, and namespace used by the application.

## 11. Redis data safety

Redis contains coordination state used by active application instances. Avoid deleting application keys while instances are running unless you understand the consequences. Removing global capacity, lease records, policy data, or token-bucket state can disrupt decisions and allocation behavior.

Before maintenance:
1. Identify the application instances using the Redis deployment.
2. Determine whether active leases and policy state exist.
3. Plan a controlled maintenance window.
4. Follow the environment's backup and recovery procedures.
5. Verify application behavior after maintenance.

Resetting Redis data may be acceptable in a disposable local development environment. Production data should be handled through a documented operational procedure.

## 12. Availability and production considerations

Redis is a critical dependency for the Redis-backed coordination paths. Lua scripts provide atomicity, but they do not provide availability during a Redis outage.

For production, evaluate:
- Replication and automatic failover.
- Multi-AZ deployment where appropriate.
- Authentication and network access controls.
- TLS for client connections.
- Encryption at rest.
- Backup and restore procedures.
- Monitoring, alerting, and capacity planning.
- Application behavior during Redis outages.

A successful multi-instance coordination test does not prove Redis failure recovery or high availability. Validate those properties against the Redis deployment and application configuration you actually operate.

## Related documentation

- [Installation](../getting-started/installation.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Failure Handling](../architecture/failure-handling.md)
