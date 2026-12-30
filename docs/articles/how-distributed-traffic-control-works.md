# How Distributed Traffic Control Works: Redis, Leases, and Global Capacity Coordination

> **Historical architecture note:** This article describes the earlier standalone, multi-gateway application design. It is retained as engineering background and does not describe the v2.0.0 library integration model or promise that the illustrated gateway deployment is part of the current starter artifacts.

## 1. The Problem: Rate Limiting in Distributed Systems

Rate limiting becomes more complicated when an application runs across multiple instances.

Consider an application with three gateway instances:

- Gateway 1
- Gateway 2
- Gateway 3

Suppose the system must enforce a global capacity of 100 requests.

If every gateway maintains an independent counter, each instance can make decisions without knowing what the others have consumed. The combined traffic can exceed the intended global limit.

A distributed system therefore needs a shared coordination mechanism.

**Distributed Traffic Control** addresses this problem using Redis-backed coordination, atomic operations, and multiple gateway instances.

## 2. High-Level Architecture

The architecture consists of multiple Spring Boot gateway instances connected to shared Redis state.

```text
                  Incoming Requests
                         |
                         v
                  Load Balancer
                         |
             +-----------+-----------+
             |           |           |
             v           v           v
         Gateway 1   Gateway 2   Gateway 3
             |           |           |
             +-----------+-----------+
                         |
                         v
                       Redis
                  Shared State
                         |
             +-----------+-----------+
             |                       |
             v                       v
       Lease Coordination      Distributed
                              Token Bucket
```

Each gateway processes traffic evaluation requests while Redis provides the shared coordination layer.

The system also integrates:

- Micrometer and Prometheus for metrics.
- Grafana for dashboards.
- OpenTelemetry and Jaeger for distributed tracing.

## 3. Why Redis?

Each gateway has its own process memory.

Local memory is useful for tracking local state, but it cannot independently represent the global state shared by all gateway instances.

Redis provides a common coordination point.

The application stores shared information such as:

- Global capacity.
- Lease state.
- Distributed token-bucket state.
- Policy data.

This allows multiple gateway instances to coordinate against shared state instead of relying on independent counters.

## 4. Two Distributed Coordination Mechanisms

The implementation provides two Redis-backed coordination mechanisms.

### 4.1 Lease-Based Capacity Allocation

Instead of coordinating every request against the global capacity pool, a gateway can acquire a bounded allocation of capacity.

For example, consider a global capacity of 100 units.

| Operation | Global available capacity |
|---|---:|
| Initial capacity | 100 |
| Gateway 1 acquires 10 | 90 |
| Gateway 2 acquires 10 | 80 |
| Gateway 3 acquires 10 | 70 |

Each gateway can consume capacity from its own lease.

Suppose Gateway 1 consumes four units from its allocation of ten. It has six units remaining.

When it releases the lease, the unused six units can return to the global pool.

The important distinction is:

- Acquiring a lease reserves capacity from the global pool.
- Consuming from the lease reduces its remaining capacity.
- Consuming from a lease does not decrement the global pool a second time.

### 4.2 Distributed Token Bucket

The second mechanism is a distributed token bucket.

Unlike lease-based allocation, gateways do not first acquire a local lease for every token-bucket decision.

Instead, they operate against the same Redis-backed bucket.

The token-bucket Lua script:

1. Reads the configured bucket capacity and refill rate.
2. Obtains the current time from Redis using `TIME`.
3. Calculates the tokens that should be refilled.
4. Updates the bucket state.
5. Checks whether a token is available.
6. Consumes a token when permitted.

If fewer than one token is available, the script returns a rejection result.

Both mechanisms provide atomic Redis-backed state transitions, but their execution paths are different.

## 5. Why Redis Lua Scripts?

Distributed coordination often involves multiple dependent operations.

For example, lease acquisition may require:

1. Reading global capacity.
2. Reclaiming expired leases.
3. Decrementing the available pool.
4. Creating a lease.
5. Updating the lease registry.

If these operations execute independently, concurrent gateway instances may interleave their commands and observe inconsistent intermediate state.

Redis Lua scripts provide an atomic execution boundary.

Redis executes the script without interleaving commands from other clients during its execution.

This protects critical state transitions.

However, atomicity is not the same as high availability or durability. Those properties depend on Redis deployment and operational configuration.

## 6. Understanding the Lease Lifecycle

A lease represents a temporary allocation of shared quota capacity to a gateway node.

The implementation tracks lease information including:

- Lease identifier.
- Quota key.
- Owning node identifier.
- Allocated capacity.
- Remaining capacity.
- Issuance timestamp.
- Expiration timestamp.

Each gateway maintains local lease tracking through an in-memory lease store, while Redis maintains shared coordination state.

The lifecycle includes:

1. **Acquisition:** A gateway requests capacity.
2. **Consumption:** Requests consume capacity from the allocated lease.
3. **Renewal:** A lease can have its expiration extended.
4. **Release:** Unused capacity is returned when a lease is released.
5. **Expiration:** An expired lease can be reclaimed during a later acquisition.

An important implementation detail is that expired leases are reclaimed lazily during a subsequent acquisition. There is no dedicated background expiration worker.

The allocator also checks lease ownership and remaining capacity before reusing a local lease.

## 7. Concurrency and Ownership

Distributed coordination requires more than a shared Redis connection.

The implementation uses multiple safeguards:

| Mechanism | Responsibility |
|---|---|
| Redis Lua scripts | Atomic distributed state transitions |
| Node ownership validation | Protects lease ownership |
| `ConcurrentHashMap` | Supports concurrent local lease tracking |
| `lifecycleLock` | Serializes allocator lifecycle operations |
| Lease expiration | Limits the lifetime of allocations |
| Shutdown guard | Prevents repeated shutdown processing |

A local lock protects one allocator instance. It does not coordinate different gateway processes.

Cross-node coordination is provided by Redis.

## 8. Observability

Distributed systems need visibility into both application behavior and coordination operations.

The project integrates:

- **Prometheus:** Collects metrics from gateway instances.
- **Grafana:** Visualizes traffic decisions and operational metrics.
- **OpenTelemetry:** Provides tracing instrumentation.
- **Jaeger:** Displays distributed traces.

The lease coordinator instruments operations such as:

| Operation | Observation |
|---|---|
| Lease acquisition | `redis.lease.acquire` |
| Lease consumption | `redis.lease.consume` |
| Lease renewal | `redis.lease.renew` |
| Lease release | `redis.lease.release` |
| Token consumption | `redis.token-bucket.consume` |

These observations help investigate the behavior of Redis-backed coordination.

## 9. Running Multiple Gateways

The local Docker Compose environment starts three gateway instances connected to the same Redis service.

The gateways expose:

| Component | Local endpoint |
|---|---|
| Gateway 1 | `http://localhost:8081` |
| Gateway 2 | `http://localhost:8082` |
| Gateway 3 | `http://localhost:8083` |
| Redis | `localhost:6379` |
| Prometheus | `http://localhost:9090` |
| Grafana | `http://localhost:3000` |
| Jaeger | `http://localhost:16686` |

During the demonstration, evaluation requests were successfully processed through all three gateways.

Prometheus reported all three gateway targets as healthy, and Jaeger displayed collected traces.

This validates the demonstrated local integration path. It does not establish linear throughput scaling or Redis high availability.

## 10. Important Design Limitations

The current implementation has several characteristics worth understanding:

- Global capacity and distributed token-bucket state are stored in Redis.
- Lease tracking and parts of the quota coordination path are maintained in application memory.
- Expired leases are reclaimed during later acquisition rather than by a background worker.
- There is no automatic lease-renewal scheduler.
- Redis Lua atomicity does not guarantee Redis high availability.
- Multi-gateway throughput should be evaluated using measured benchmarks rather than assumed to scale linearly.

The local Docker Compose environment uses a single Redis instance. Redis failover and production-grade high availability require separate validation.

## 11. Conclusion

Distributed traffic control is not simply a matter of maintaining a counter.

It requires shared state, atomic operations, ownership safeguards, capacity recovery, and observability.

This project demonstrates two approaches to distributed coordination:

- Lease-based capacity allocation.
- Direct distributed token-bucket consumption.

Redis provides the shared coordination layer, while Spring Boot gateway instances process traffic evaluation requests.

The goal is to provide both a usable engineering tool and a practical learning resource for developers interested in distributed systems.

## Further Reading

Explore the repository documentation:

- Architecture Overview
- Distributed Coordination
- Lease Lifecycle
- Failure Handling
- Redis Operations
- Benchmark and Validation
- Getting Started

**Repository:** https://github.com/yashdotdev13/distributed-traffic-control