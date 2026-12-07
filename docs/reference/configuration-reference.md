# Configuration Reference

This document provides a reference for configuring Distributed Traffic Control.

The application uses Spring Boot externalized configuration. Most application settings are defined in `application.properties` and can be overridden through environment variables.

The same application configuration can therefore be used for local development, Docker Compose, and deployed gateway instances.

## 1. Configuration overview

The configuration is organized into these areas:

| Area | Purpose |
|---|---|
| Application | Application name and HTTP server port |
| Redis | Redis connection settings |
| Allocation | Gateway identity and lease configuration |
| Bootstrap | Initial global capacity registration and retry behavior |
| Redis keys | Namespace for Redis key generation |
| Health | Actuator health and readiness configuration |
| Observability | OpenTelemetry tracing and metrics export |

## 2. Application configuration

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `spring.application.name` | — | `distributed-traffic-control` | Application name |
| `server.port` | `SERVER_PORT` | `8081` | HTTP server port |

Example:

```properties
spring.application.name=distributed-traffic-control
server.port=${SERVER_PORT:8081}
```

In Docker Compose, all gateway containers listen on port `8081` internally. Different host ports expose the individual instances.

## 3. Redis configuration

Redis is used for shared policy state, distributed leases, global capacity coordination, and distributed token-bucket state.

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `spring.data.redis.host` | `REDIS_HOST` | `localhost` | Redis hostname |
| `spring.data.redis.port` | `REDIS_PORT` | `6379` | Redis port |

Example:

```properties
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
```

### Environment-specific values

**Local application running outside Docker:**

```dotenv
REDIS_HOST=localhost
REDIS_PORT=6379
```

**Application running inside Docker Compose:**

```dotenv
REDIS_HOST=redis
REDIS_PORT=6379
```

The hostname `redis` refers to the Redis service on the Docker Compose network. When the application runs directly on the host, use the host-accessible Redis address instead.

## 4. Allocation configuration

Allocation settings are defined using the `allocation` configuration prefix.

The properties are bound through `AllocationProperties`, which uses Spring Boot's `@ConfigurationProperties` and validation.

| Property | Environment variable | Default | Validation / description |
|---|---|---|---|
| `allocation.node-id` | `NODE_ID` | `local-node` | Required, non-blank gateway identifier |
| `allocation.lease-duration` | `LEASE_DURATION` | `PT30S` | Lease duration; must be positive |
| `allocation.lease-capacity` | `LEASE_CAPACITY` | `10` | Lease capacity; minimum 1 |

Example:

```properties
allocation.node-id=${NODE_ID:local-node}
allocation.lease-duration=${LEASE_DURATION:PT30S}
allocation.lease-capacity=${LEASE_CAPACITY:10}
```

### Node identity

Each gateway instance should use a unique `NODE_ID`.

Example:

```dotenv
NODE_ID=gateway-1
```

For a three-gateway deployment:

| Gateway | NODE_ID |
|---|---|
| Gateway 1 | `gateway-1` |
| Gateway 2 | `gateway-2` |
| Gateway 3 | `gateway-3` |

Unique node identifiers allow lease ownership to be associated with the gateway that acquired the lease.

### Lease duration

The lease duration is configured using a Java `Duration` value.

Examples:

| Value | Duration |
|---|---|
| `PT10S` | 10 seconds |
| `PT30S` | 30 seconds |
| `PT1M` | 1 minute |
| `PT5M` | 5 minutes |

The configured duration determines the initial lifetime of an allocated lease.

### Lease capacity

`LEASE_CAPACITY` controls the configured capacity requested by the allocation strategy for a lease.

For example:

```dotenv
LEASE_CAPACITY=10
```

The actual allocation is subject to the available global capacity and the allocation strategy.

## 5. Bootstrap configuration

The application registers initial global capacity during startup through `GlobalCapacityBootstrap`.

The bootstrap configuration is defined under the `allocation.bootstrap` prefix.

| Property | Environment variable | Default | Validation / description |
|---|---|---|---|
| `allocation.bootstrap.max-attempts` | `ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS` | `5` | Minimum 1; maximum startup registration attempts |
| `allocation.bootstrap.retry-delay-ms` | `ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS` | `1000` | Minimum 0; delay between retry attempts in milliseconds |

Example:

```properties
allocation.bootstrap.max-attempts=${ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS:5}
allocation.bootstrap.retry-delay-ms=${ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS:1000}
```

### Startup behavior

During application startup, the bootstrap component registers capacity for:

- The default policy.
- The `/api/orders` resource.

If registration encounters a runtime exception, the bootstrap process retries according to the configured values.

If all attempts fail, startup fails with an `IllegalStateException`.

An interrupted retry restores the thread's interrupted status and causes startup to fail.

## 6. Redis key namespace

Redis key configuration is defined under:

```text
traffic-control.redis
```

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `traffic-control.redis.key-namespace` | `REDIS_KEY_NAMESPACE` | `traffic-control` | Namespace used by `RedisKeyBuilder` |

Example:

```properties
traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
```

The namespace helps organize application keys and avoid collisions with other applications sharing Redis.

For example, with the default namespace:

```text
traffic-control:policies:default
traffic-control:policies:resources
traffic-control:quota:...
traffic-control:lease:...
```

`RedisKeyProperties` validates that the namespace is non-blank and applies the custom namespace validator.

**Implementation note:** The current `RedisLeaseCoordinator` contains a hardcoded `traffic-control:token-bucket:` key prefix in its token-bucket path instead of using the configured `RedisKeyBuilder` namespace. Consequently, changing `REDIS_KEY_NAMESPACE` does not currently change those token-bucket keys. Review this behavior before using a custom namespace.

See [Redis Operations](../operations/redis-operations.md) for the key layout and operational details.

## 7. Health and readiness configuration

The application exposes selected Spring Boot Actuator endpoints.

```properties
management.endpoints.web.exposure.include=health,info,prometheus
management.endpoint.health.probes.enabled=true
management.endpoint.health.group.readiness.include=readinessState,redis
management.endpoint.health.show-details=never
```

| Property | Value | Purpose |
|---|---|---|
| `management.endpoints.web.exposure.include` | `health,info,prometheus` | Exposes selected management endpoints |
| `management.endpoint.health.probes.enabled` | `true` | Enables health probe support |
| `management.endpoint.health.group.readiness.include` | `readinessState,redis` | Includes application readiness and Redis health |
| `management.endpoint.health.show-details` | `never` | Prevents health details from being shown |

Available endpoints include:

| Endpoint | Purpose |
|---|---|
| `/actuator/health` | Application health |
| `/actuator/info` | Application information |
| `/actuator/prometheus` | Prometheus metrics |

## 8. OpenTelemetry tracing configuration

The application exports traces using the OTLP protocol.

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `management.opentelemetry.tracing.export.otlp.endpoint` | `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` | `http://localhost:4318/v1/traces` | OTLP trace export endpoint |
| `management.tracing.sampling.probability` | `TRACING_SAMPLING_PROBABILITY` | `1.0` | Trace sampling probability |
| `management.otlp.metrics.export.enabled` | — | `false` | Disables OTLP metrics export |

Example:

```properties
management.opentelemetry.tracing.export.otlp.endpoint=${OTEL_EXPORTER_OTLP_TRACES_ENDPOINT:http://localhost:4318/v1/traces}
management.tracing.sampling.probability=${TRACING_SAMPLING_PROBABILITY:1.0}
management.otlp.metrics.export.enabled=false
```

### Local configuration

When the application and Jaeger run directly on the host:

```dotenv
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://localhost:4318/v1/traces
TRACING_SAMPLING_PROBABILITY=1.0
```

### Docker Compose configuration

When the application runs inside Docker Compose:

```dotenv
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://jaeger:4318/v1/traces
TRACING_SAMPLING_PROBABILITY=1.0
```

The hostname `jaeger` resolves to the Jaeger service on the Compose network.

A sampling probability of `1.0` samples every trace. This is useful for local debugging, but production deployments should select a sampling probability appropriate for their traffic volume and observability requirements.

## 9. Docker Compose environment variables

The Compose deployment also supports infrastructure and resource-limit configuration through `.env`.

| Variable | Default | Used by |
|---|---|---|
| `REDIS_VERSION` | `7.4` | Redis image version |
| `JAEGER_VERSION` | `2.22.0` | Jaeger image version |
| `PROMETHEUS_VERSION` | `v3.13.4` | Prometheus image version |
| `GRAFANA_VERSION` | `13.2.4` | Grafana image version |
| `GATEWAY_CPUS` | `1.0` | CPU limit per gateway |
| `GATEWAY_MEMORY` | `512M` | Memory limit per gateway |
| `REDIS_MEMORY` | `256M` | Redis memory limit |

These values are defined in the Docker Compose configuration and `.env.example`, rather than being application properties.

Example `.env`:

```dotenv
REDIS_VERSION=7.4
JAEGER_VERSION=2.22.0
PROMETHEUS_VERSION=v3.13.4
GRAFANA_VERSION=13.2.4

GATEWAY_CPUS=1.0
GATEWAY_MEMORY=512M
REDIS_MEMORY=256M
```

After changing image versions or resource limits, recreate the affected containers:

```powershell
docker compose up -d --force-recreate
```

## 10. Example gateway configuration

The following example combines the main application settings for one gateway instance:

```dotenv
SERVER_PORT=8081

REDIS_HOST=redis
REDIS_PORT=6379

NODE_ID=gateway-1
LEASE_DURATION=PT30S
LEASE_CAPACITY=10

ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS=5
ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS=1000

REDIS_KEY_NAMESPACE=traffic-control

OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://jaeger:4318/v1/traces
TRACING_SAMPLING_PROBABILITY=1.0
```

For multiple gateway instances, configure a different `NODE_ID` for each instance while keeping the shared Redis connection and namespace consistent.

## 11. Configuration validation

The project validates important configuration values during application startup.

| Configuration | Validation |
|---|---|
| `allocation.node-id` | Must not be blank |
| `allocation.lease-duration` | Must be positive |
| `allocation.lease-capacity` | Must be at least 1 |
| `allocation.bootstrap.max-attempts` | Must be at least 1 |
| `allocation.bootstrap.retry-delay-ms` | Must not be negative |
| `traffic-control.redis.key-namespace` | Must not be blank and must pass the custom namespace validator |

Invalid configuration can prevent the application from starting.

For operational troubleshooting, see the [Troubleshooting Guide](../guides/troubleshooting.md).

## 12. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration Guide](../getting-started/configuration.md)
- [Redis Operations](../operations/redis-operations.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Monitoring](../guides/monitoring.md)
- [Deployment](../guides/deployment.md)