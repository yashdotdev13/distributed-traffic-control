# Configuration Reference

Version 2.0.0 is configured as a Spring Boot library. The properties below are the library-specific settings and the Spring Boot Redis connection settings used by the Redis starter. Consumer applications retain ownership of their HTTP server, Actuator, tracing, metrics exporters, and deployment configuration.

## 1. Starter behavior

| Starter | Configuration |
|---|---|
| `distributed-traffic-control-spring-boot-starter` | Local in-memory implementations |
| `distributed-traffic-control-spring-boot-starter-redis` | Redis-backed lease coordination and policy storage |
| `distributed-traffic-control-spring-boot-starter-web` | Optional MVC integration |

## 2. Allocation properties

These properties use the `allocation` prefix.

| Property | Default | Description |
|---|---|---|
| `allocation.node-id` | `local-node` | Node identity used by lease allocation |
| `allocation.lease-duration` | `30s` | Initial lease duration |
| `allocation.lease-capacity` | `10` | Requested lease capacity |

Example:

```properties
allocation.node-id=local-node
allocation.lease-duration=30s
allocation.lease-capacity=10
```

Use a distinct node ID for each application instance participating in Redis-backed coordination. Keep the node ID stable for the lifetime of that instance.

## 3. Redis connection properties

The Redis starter uses Spring Boot's Redis connection configuration:

| Property | Common default | Description |
|---|---|---|
| `spring.data.redis.host` | `localhost` | Redis hostname |
| `spring.data.redis.port` | `6379` | Redis port |

Example for an application running outside Docker:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

When the consumer runs in Docker Compose, use the Redis service name as the host, for example `redis`.

## 4. Traffic-control Redis properties

| Property | Default | Description |
|---|---|---|
| `traffic-control.redis.key-namespace` | `traffic-control` | Namespace used when building Redis keys |

Example:

```properties
traffic-control.redis.key-namespace=traffic-control
```

The Redis starter also exposes a failure-handling strategy property:

| Property | Default | Description |
|---|---|---|
| `traffic-control.failure-handling.redis-strategy` | `FAIL_CLOSED` | Declared Redis failure strategy setting |

**Implementation limitation:** `FAIL_OPEN` and `FAIL_CLOSED` are configuration values, but the current v2 runtime does not implement automatic fallback behavior based on this setting. Do not rely on it as an operational failover switch.

## 5. Environment-variable examples

Spring Boot relaxed binding allows environment variables to override the corresponding properties. For example:

```dotenv
ALLOCATION_NODE_ID=orders-service-1
ALLOCATION_LEASE_DURATION=30s
ALLOCATION_LEASE_CAPACITY=10
SPRING_DATA_REDIS_HOST=redis
SPRING_DATA_REDIS_PORT=6379
TRAFFIC_CONTROL_REDIS_KEY_NAMESPACE=traffic-control
TRAFFIC_CONTROL_FAILURE_HANDLING_REDIS_STRATEGY=FAIL_CLOSED
```

Use environment-specific values for Redis host, credentials, TLS, and other connection settings as required by the consumer's deployment.

## 6. Local and Redis-backed state

With the base starter, the library uses in-memory implementations. State is local to the application process and is not shared between multiple instances.

With the Redis starter, supported policy storage and distributed lease coordination use Redis. Redis availability, authentication, network access, persistence, replication, and high availability must be configured by the consuming application and its infrastructure.

## 7. Configuration ownership

The library does not own the consumer application's:

- `server.port` or application name;
- Actuator exposure and health groups;
- Prometheus or OTLP exporter endpoints;
- Docker Compose resource limits;
- container image versions or deployment environment variables.

Configure those settings in the consuming Spring Boot application when needed. They are not library-specific properties.

## 8. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration Guide](../getting-started/configuration.md)
- [Redis Operations](../operations/redis-operations.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Monitoring](../guides/monitoring.md)
- [Deployment](../guides/deployment.md)
