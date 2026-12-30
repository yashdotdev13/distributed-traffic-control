# Configuration

Distributed Traffic Control v2 uses Spring Boot auto-configuration. The configuration you need depends on the starter in your application.

This guide focuses on the reusable library configuration. Settings from the legacy gateway application, such as its Docker Compose ports, startup bootstrap, Actuator probes, and tracing exporter, are not library starter properties and are intentionally not documented here.

## 1. Choose the integration

- **Base starter:** uses the in-memory implementations. No Redis connection is required.
- **Redis starter:** enables Redis-backed policy storage and lease coordination. Configure a reachable Redis instance.
- **Web starter:** adds the optional Spring MVC integration on top of the base starter. It does not by itself turn the library into a reverse proxy or gateway.

## 2. Redis connection

When using the Redis starter, configure the connection with Spring Boot's standard Redis properties.

For a local Redis instance:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

For an application running in Docker Compose, use the Redis service name on the shared container network:

```properties
spring.data.redis.host=redis
spring.data.redis.port=6379
```

These are Spring Boot properties, not custom Distributed Traffic Control properties. Configure authentication, TLS, or other connection options according to your Redis deployment and Spring Boot's Redis configuration support.

## 3. Lease allocation properties

The allocation configuration uses the `allocation` prefix.

| Property | Description | Default |
|---|---|---|
| `allocation.node-id` | Identifier for the node participating in lease coordination | `local-node` |
| `allocation.lease-duration` | Lease lifetime | `30s` |
| `allocation.lease-capacity` | Capacity associated with a lease | `10` |

Example:

```properties
allocation.node-id=orders-api-node-1
allocation.lease-duration=30s
allocation.lease-capacity=10
```

Give each application instance a distinct node ID when instances participate in the same distributed coordination setup. Keep the lease settings consistent with the capacity and coordination behavior you intend to operate.

## 4. Redis-specific properties

The Redis integration provides the following project-specific settings:

| Property | Description | Default |
|---|---|---|
| `traffic-control.redis.key-namespace` | Namespace used to group the library's Redis keys | `traffic-control` |
| `traffic-control.failure-handling.redis-strategy` | Strategy used when Redis operations fail | `FAIL_CLOSED` |

Example:

```properties
traffic-control.redis.key-namespace=orders-traffic-control
traffic-control.failure-handling.redis-strategy=FAIL_CLOSED
```

Use the same key namespace across instances that must coordinate through the same Redis-backed state. Different namespaces isolate their Redis key spaces.

The Redis failure strategy controls how the integration behaves when Redis is unavailable or an operation fails. `FAIL_CLOSED` is the documented default; choose a different supported strategy only after checking the operational implications for your application.

## 5. Example configurations

### Base starter

The base starter uses in-memory implementations, so no Redis settings are required:

```properties
allocation.node-id=local-node
allocation.lease-duration=30s
allocation.lease-capacity=10
```

In-memory state is local to the application process. It is not shared automatically between multiple application instances.

### Redis starter

For a Redis-backed deployment:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379

allocation.node-id=orders-api-node-1
allocation.lease-duration=30s
allocation.lease-capacity=10

traffic-control.redis.key-namespace=orders-traffic-control
traffic-control.failure-handling.redis-strategy=FAIL_CLOSED
```

For multiple instances, configure a unique `allocation.node-id` per instance while keeping the Redis connection and key namespace consistent for instances that should share coordination state.

## 6. Override properties with environment variables

Spring Boot supports externalized configuration, so values can be supplied through environment variables instead of being committed to `application.properties`.

For example:

```powershell
$env:SPRING_DATA_REDIS_HOST = "localhost"
$env:SPRING_DATA_REDIS_PORT = "6379"
$env:ALLOCATION_NODE_ID = "orders-api-node-1"
$env:ALLOCATION_LEASE_DURATION = "30s"
$env:ALLOCATION_LEASE_CAPACITY = "10"
$env:TRAFFIC_CONTROL_REDIS_KEY_NAMESPACE = "orders-traffic-control"
$env:TRAFFIC_CONTROL_FAILURE_HANDLING_REDIS_STRATEGY = "FAIL_CLOSED"
```

Spring Boot's relaxed binding maps these environment variable names to the corresponding property names.

## 7. Configuration guidance

- Use the base starter when process-local in-memory state is sufficient.
- Use the Redis starter when multiple application instances need shared Redis-backed coordination.
- Assign a distinct node ID to each participating instance.
- Keep the Redis key namespace consistent across instances that should share state.
- Make Redis connectivity and failure behavior part of your deployment readiness and operational planning.
- Do not assume in-memory state is distributed across application instances.

## Related guides

- [Installation](installation.md) — select and add a starter.
- [Quick Start](quick-start.md) — run the Spring Boot consumer example.
- [Architecture Overview](../architecture/overview.md) — understand the library modules and integration design.
- [Distributed Coordination](../architecture/distributed-coordination.md) — learn about shared coordination.
