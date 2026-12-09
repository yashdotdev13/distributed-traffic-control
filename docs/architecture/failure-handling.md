# Failure Handling

Distributed Traffic Control runs across multiple gateway instances and uses Redis to coordinate shared capacity. Failures can occur at different layers: an individual gateway, Redis, a lease operation, or application startup.

This document describes the failure-handling mechanisms implemented in the application and the recovery behavior validated during deployment.

## 1. Failure-handling objectives

The architecture addresses several failure scenarios:

- Gateway instance becomes unavailable.
- Redis becomes unavailable.
- Lease acquisition or consumption fails.
- A lease expires before it can be consumed.
- Global capacity registration fails during startup.
- An application shuts down while holding active leases.

The system separates local request enforcement from distributed capacity coordination. This allows some request decisions to remain local while distributed operations continue to depend on Redis.

## 2. Failure-handling overview

```mermaid
flowchart TD
    A[Failure detected] --> B{Failure type}

    B -->|Gateway failure| C[Load balancer removes unhealthy gateway]
    C --> D[Remaining healthy gateways serve traffic]

    B -->|Redis operation failure| E[Redis operation reports failure]
    E --> F[Request or startup operation fails]
    F --> G[Investigate Redis connectivity and availability]

    B -->|Lease expired| H[Allocator discards stale local lease]
    H --> I[Coordinator attempts release]
    I --> J[Later acquisition reclaims expired capacity]

    B -->|Startup registration failure| K[Retry capacity registration]
    K --> L{Attempts exhausted?}
    L -->|No| K
    L -->|Yes| M[Application startup fails]

    B -->|Graceful shutdown| N[Release locally tracked leases]
```

## 3. Gateway instance failure

A gateway instance can become unavailable because of:

- Process termination.
- Container failure.
- Machine failure.
- Deployment or restart.
- Application health-check failure.

The architecture uses multiple gateway instances that share Redis-backed coordination.

When one gateway becomes unavailable, traffic can continue through the remaining healthy instances, provided the load-balancing layer routes requests only to healthy targets.

### Failure isolation

Each gateway has its own:

- Spring Boot application process.
- Local quota state.
- In-memory lease store.
- Gateway node identifier.

Redis coordinates the shared global capacity and lease state.

This separation allows healthy gateways to continue processing traffic without depending on the failed gateway's in-memory state.

### Gateway failure validation

A controlled gateway failure experiment was performed in the AWS deployment.

The procedure was:

1. Stop `gateway-2`.
2. Verify that the Application Load Balancer marks the instance unhealthy.
3. Send traffic through the public ALB endpoint.
4. Verify that the remaining gateways continue serving requests.
5. Restart `gateway-2`.
6. Verify that its application health endpoint returns `UP`.
7. Confirm that the ALB target group marks all three gateways healthy again.

The observed behavior was:

```text
Before failure:
gateway-1  UP
gateway-2  UP
gateway-3  UP

During failure:
gateway-1  UP
gateway-2  STOPPED
gateway-3  UP

After recovery:
gateway-1  UP
gateway-2  UP
gateway-3  UP
```

Ten successive public requests were successfully processed during the AWS failure window.

This validates gateway-level failure isolation and recovery in the tested deployment.

It does not establish that Redis failure is tolerated in the same way.

## 4. Redis unavailability

Redis is a critical dependency for distributed coordination.

The application uses Redis for:

- Global capacity registration.
- Distributed lease acquisition.
- Lease consumption.
- Lease renewal.
- Lease release.
- Distributed token-bucket state.

If Redis becomes unavailable, operations requiring Redis cannot complete normally.

### Expected impact

| Operation | Impact when Redis is unavailable |
|---|---|
| Local quota evaluation | Can execute using the in-memory quota coordinator |
| Distributed lease acquisition | Cannot complete normally |
| Distributed lease consumption | Cannot complete normally |
| Lease renewal | Cannot complete normally |
| Lease release | Cannot complete normally |
| Distributed token-bucket consumption | Cannot complete normally |
| Global capacity registration | Cannot complete normally |

The local quota path and distributed path are distinct. However, a request that needs distributed capacity still depends on Redis.

### Failure behavior

The Redis coordinator executes commands and Lua scripts through `StringRedisTemplate`.

Redis connection or command failures can surface as runtime exceptions from the underlying Redis operations.

The inspected implementation does not provide a general Redis-outage fallback that transparently switches distributed lease coordination to independent per-gateway global capacity.

This is intentional from a correctness perspective: allowing each gateway to independently allocate the same shared capacity during a Redis outage could violate the global capacity boundary.

**Important:** Do not interpret local quota availability as proof that the complete traffic-control service can continue making every decision without Redis.

### Recovery considerations

When Redis becomes available again:

1. Verify Redis connectivity.
2. Verify that the gateway's Redis connection can execute commands.
3. Check the Redis-backed global capacity and lease state.
4. Verify gateway readiness.
5. Resume or verify distributed traffic evaluation.

The application does not document an automatic Redis failover or recovery controller. Recovery depends on Redis infrastructure availability and the behavior of the running application.

## 5. Startup failure and global capacity registration

The application registers initial global capacity through `GlobalCapacityBootstrap`.

This component implements Spring Boot's `ApplicationRunner` interface.

During startup, it registers capacity for:

```text
Policy:  Default policy
Resource: /api/orders
```

If registration throws a `RuntimeException`, the bootstrap component retries the operation.

The retry configuration is:

| Property | Default |
|---|---:|
| `allocation.bootstrap.max-attempts` | `5` |
| `allocation.bootstrap.retry-delay-ms` | `1000` |

### Startup retry flow

```mermaid
sequenceDiagram
    participant A as Spring Application
    participant B as GlobalCapacityBootstrap
    participant R as RedisLeaseCoordinator
    participant Redis

    A->>B: ApplicationRunner.run()
    B->>R: registerCapacity()
    R->>Redis: Register global capacity

    alt Registration succeeds
        Redis-->>R: Success
        R-->>B: Return
        B-->>A: Startup registration complete
    else Registration fails
        Redis-->>R: Error
        R-->>B: RuntimeException
        B->>B: Wait retry delay
        B->>R: Retry registration
    end

    opt All attempts fail
        B-->>A: Throw IllegalStateException
        Note over A: Application startup fails
    end
```

If all configured attempts fail, the component throws an `IllegalStateException`.

If the retry thread is interrupted, it restores the interrupt flag and fails startup with an `IllegalStateException`.

This is a bounded startup retry mechanism. It is not a general-purpose retry policy for every Redis operation during application runtime.

## 6. Lease acquisition and consumption failures

Lease operations are coordinated through `LeaseCoordinator`.

The Redis implementation performs distributed state mutations using Lua scripts.

### Lease acquisition failure

A lease may not be acquired when:

- The global capacity key is missing.
- The requested capacity is invalid.
- Insufficient global capacity is available.
- The Redis operation itself fails.

When the coordinator returns an empty result, the allocator does not store a new lease.

The traffic decision engine can then reject the request when no usable capacity is available.

An infrastructure exception from Redis is different from an ordinary unsuccessful acquisition. The inspected code does not convert every Redis exception into an empty lease result.

### Lease consumption failure

The Redis consumption script checks:

- Lease existence.
- Node ownership.
- Expiration.
- Remaining capacity.

The script returns distinct negative result codes for unsuccessful consumption:

| Result code | Meaning |
|---:|---|
| `-1` | Lease does not exist |
| `-2` | Lease belongs to another node |
| `-3` | Lease has expired |
| `-4` | Lease has no remaining capacity |

The allocator responds to a failed consumption by removing the local lease entry and attempting to release the distributed lease.

If the lease has already expired or disappeared, the release operation may not be able to release it. Expiration reclamation provides a recovery path for unused capacity.

## 7. Lease expiration and stale state

A gateway can retain a local lease reference after the corresponding distributed lease is no longer usable.

The allocator checks whether a locally tracked lease can still be consumed.

If the lease is stale:

1. Remove the stale lease entry from the local lease store.
2. Do not attempt to release the lease when it has already expired.
3. Request a replacement lease when needed.

For an active but incompatible lease, the allocator first attempts to release it through the coordinator. If release fails, the existing local entry is retained and replacement allocation is not attempted.

The Redis acquisition script also checks the expiration registry and reclaims expired leases.

This is important when a gateway crashes before it can release its leases.

### Gateway crash scenario

```mermaid
sequenceDiagram
    participant G1 as Gateway 1
    participant G2 as Gateway 2
    participant R as Redis

    G1->>R: Acquire lease
    R-->>G1: Lease allocated
    Note over G1: Gateway 1 uses part of its lease

    G1-xG1: Gateway process crashes

    Note over R: Lease remains until expiry

    G2->>R: Request another lease
    R->>R: Find expired leases
    R->>R: Reclaim unused capacity
    R-->>G2: Process acquisition
```

The reclamation is performed during a later acquisition. There is no dedicated background expiration worker in the inspected implementation.

## 8. Graceful shutdown

Graceful shutdown is implemented through `CapacityAllocatorShutdownHandler`.

The handler listens for Spring's `ContextClosedEvent` and invokes `CapacityAllocator.releaseAll()`.

The allocator:

- Prevents new allocations after shutdown begins.
- Rejects consumption attempts after shutdown begins.
- Iterates over locally tracked leases.
- Releases leases owned by the current node.
- Removes locally tracked entries after successful release.
- Collects failures and reports them as an aggregated exception.

The shutdown handler catches runtime failures and logs them.

If the application terminates unexpectedly and cannot execute graceful shutdown, Redis lease expiration and subsequent reclamation provide the recovery mechanism.

See [Lease Lifecycle](lease-lifecycle.md) and [Graceful Shutdown](../operations/graceful-shutdown.md).

## 9. Health checks and readiness

The application exposes Spring Boot Actuator health endpoints.

The main health endpoint is:

```http
GET /actuator/health
```

The configuration enables health probes and includes Redis in the readiness health group:

```properties
management.endpoint.health.probes.enabled=true
management.endpoint.health.group.readiness.include=readinessState,redis
management.endpoint.health.show-details=never
```

This allows the readiness group to account for both application readiness and Redis health.

The Docker Compose gateway health check uses:

```text
http://localhost:8081/actuator/health
```

Redis has a separate Docker health check using:

```bash
redis-cli ping
```

The Compose gateway services wait for Redis to become healthy before starting.

These checks help detect unavailable dependencies and unhealthy application instances. They do not provide Redis high availability or automatically restore lost Redis data.

## 10. Observability during failures

The application uses Micrometer observations and metrics to make important operations observable.

Relevant observation names include:

```text
traffic.decision
traffic.policy.lookup
traffic.quota.evaluate
traffic.lease.allocate
traffic.lease.consume

redis.lease.acquire
redis.lease.consume
redis.lease.renew
redis.lease.release
redis.token-bucket.consume
```

These observations can help investigate:

- Increased request-decision latency.
- Failed lease allocation.
- Lease consumption failures.
- Redis operation latency.
- Unexpected application errors.

Prometheus and Grafana provide metrics collection and visualization. Jaeger provides distributed trace inspection.

When troubleshooting, correlate application logs, gateway health, Redis availability, and the relevant operation traces.

## 11. Failure scenarios and current guarantees

| Scenario | Implemented behavior | Important limitation |
|---|---|---|
| Gateway process failure | Other healthy gateways can continue serving traffic | Depends on load balancer and shared Redis availability |
| Gateway restart | Gateway can become healthy and rejoin the load balancer | Local in-memory state is not persisted |
| Redis startup failure | Global capacity registration retries | Startup fails after all attempts are exhausted |
| Redis runtime failure | Redis operations can fail with runtime exceptions | No general distributed-coordination fallback |
| Lease expiration | Expired lease is detected and can be reclaimed | Reclamation occurs during a later acquisition |
| Lease exhaustion | Local entry is removed and release is attempted | Release may fail or find no remaining lease |
| Graceful shutdown | Attempts to release locally tracked leases | Unexpected process termination cannot run the handler |
| Redis infrastructure failure | Health checks can detect Redis unavailability | Automatic Redis failover is not implemented by the application |

## 12. Production considerations

The following are operational recommendations, not claims about features already implemented by the application.

For production deployments, consider:

- Redis replication and automatic failover.
- Multi-AZ Redis deployment.
- Redis authentication and TLS.
- Persistence and backup/recovery procedures.
- Connection timeout and command timeout policies.
- Runtime retry and circuit-breaker policies where appropriate.
- Alerts for Redis connectivity, gateway readiness, and lease-operation failures.
- Controlled failure testing for Redis and gateway instances.
- Capacity and recovery testing under concurrent load.

The AWS deployment documented for this project used a single-node Redis OSS 7.1 ElastiCache deployment. It demonstrated gateway-level failure recovery, but it did not validate Redis high availability or Redis failover.

## 13. Related documentation

- [Architecture Overview](overview.md)
- [Architecture Components](components.md)
- [Distributed Coordination](distributed-coordination.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Monitoring](../guides/monitoring.md)
- [Deployment](../guides/deployment.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Production Checklist](../operations/production-checklist.md)