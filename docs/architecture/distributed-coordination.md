# Distributed Coordination

## Overview

Distributed Traffic Control supports two coordination modes:

- **Local coordination:** the base Spring Boot starter uses in-memory implementations. This is useful for a single application instance or development scenarios where coordination across instances is not required.
- **Redis-backed coordination:** the Redis starter adds shared coordination through Redis. Multiple application instances can use the same Redis-backed state to coordinate capacity and policy data.

The core module defines the traffic-control contracts and decision logic without requiring Redis or Spring Boot. The Redis module provides Redis-backed implementations, while Spring Boot auto-configuration and starter modules make those implementations available to consumer applications.

## Why distributed coordination is necessary

Each application instance has its own process memory. If multiple instances independently maintain counters for a limit that is intended to be global, they can make decisions without seeing what the other instances have consumed.

For example, three instances each maintaining a local allowance of 100 could collectively allow more than 100 operations. A shared coordination store gives the instances a common state against which they can coordinate.

~~~mermaid
flowchart TB
    A["Application instance A"]
    B["Application instance B"]
    C["Application instance C"]
    R[("Redis shared state")]

    A <--> R
    B <--> R
    C <--> R
~~~

Redis-backed coordination is optional. Applications that select the base starter do not need Redis for the local in-memory coordination path.

## Coordination models

The Redis implementation provides two coordination mechanisms.

### Lease-based capacity allocation

Lease-based allocation reserves a portion of a shared capacity pool for an application node.

A node requests a lease for a policy and resource. The coordinator reserves the requested capacity from the global pool and associates the lease with the requesting node. The node can then consume capacity from its lease.

For example, assume a global capacity of 100 units:

| Operation | Global available capacity |
|---|---:|
| Initial capacity | 100 |
| Node A acquires 10 | 90 |
| Node B acquires 10 | 80 |
| Node A consumes 1 | 80 |
| Node A releases with 6 unused | 86 |

Consuming from an acquired lease reduces the lease's remaining capacity; it does not decrement the global pool a second time. Releasing a lease returns its unused capacity to the global pool.

Leases have an owner and an expiration time. Ownership checks prevent a node from consuming or renewing another node's lease. Expired lease capacity can be reclaimed so that abandoned reservations do not remain unavailable indefinitely.

### Distributed token bucket

The distributed token bucket stores shared bucket state in Redis. Application instances execute the token-consumption operation against the same state rather than maintaining independent local buckets.

At a high level, the operation:

1. Reads the stored token count and last-refill timestamp.
2. Calculates tokens accumulated since the previous refill.
3. Caps the count at the configured bucket capacity.
4. Rejects consumption when fewer than one token is available.
5. Otherwise consumes one token and stores the updated state.

Redis Lua scripts are used for the critical state transition so concurrent clients cannot interleave the read, calculation, and update steps.

## Redis-backed implementation

The Redis module contains the Redis-specific coordination implementation. Its RedisLeaseCoordinator implements the lease coordination and distributed token-bucket contracts and communicates with Redis using Spring Data Redis.

The implementation uses Lua scripts for critical operations such as:

- Acquiring a lease and reserving global capacity.
- Consuming capacity from a lease.
- Renewing a lease.
- Releasing a lease and returning unused capacity.
- Reclaiming expired leases during a later acquisition.
- Refilling and consuming from a shared token bucket.

Running these related operations atomically avoids exposing intermediate states to other Redis clients while a coordination operation is in progress.

## Redis key namespace

Redis keys are built using the configured namespace. The default namespace is:

~~~properties
traffic-control.redis.key-namespace=traffic-control
~~~

The namespace helps keep this library's keys grouped and reduces the risk of collisions when Redis is shared with other applications.

The Redis implementation uses distinct key families for coordination state, leases, token buckets, and policy storage. The exact key layout is an implementation detail of the Redis module; applications should configure the namespace rather than construct or manipulate these keys directly.

## Policy storage and cache invalidation

The Redis starter also enables Redis-backed policy storage. This allows application instances using the same Redis coordination infrastructure to work with shared policy data.

The Redis policy implementation uses a local cache to avoid requiring every policy read to reach Redis. Policy-change notifications are distributed through Redis Pub/Sub so connected instances can invalidate their local cached policy data.

Pub/Sub is not durable storage. An instance that is disconnected when a notification is published may not receive that event. Cache expiration provides an additional safeguard, but applications should account for the behavior of their selected policy-cache configuration.

## Choosing a coordination mode

| Requirement | Recommended starter |
|---|---|
| Single-instance application or local development | distributed-traffic-control-spring-boot-starter |
| Multiple application instances sharing policy and coordination state | distributed-traffic-control-spring-boot-starter-redis |
| HTTP/MVC integration in addition to the base library | distributed-traffic-control-spring-boot-starter-web |

The Redis starter requires a working Spring Boot Redis connection. Configure the connection using the standard Spring Boot Redis properties, such as spring.data.redis.host and spring.data.redis.port.

## Important characteristics and limitations

- **Local state is instance-local:** in-memory coordination is not shared between application processes.
- **Redis provides shared coordination:** instances connected to the same Redis deployment can coordinate against shared state.
- **Lua scripts provide atomic execution:** they protect individual coordination state transitions, but do not by themselves provide Redis high availability or durability.
- **Lease capacity is reserved:** unused capacity is returned when a lease is released or reclaimed after expiration.
- **Redis Pub/Sub is transient:** policy-change notifications are not a durable event log.
- **Redis is optional:** applications can use the base starter without adopting the Redis module.

## Related documentation

- [Architecture Overview](overview.md)
- [Components](components.md)
- [Lease Lifecycle](lease-lifecycle.md)
- [Failure Handling](failure-handling.md)
- [Installation](../getting-started/installation.md)
- [Configuration](../getting-started/configuration.md)
