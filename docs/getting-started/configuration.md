# Configuration

This page documents the application configuration properties used by Distributed Traffic Control, including Redis connectivity, distributed lease allocation, gateway identity, observability, and startup initialization.

The application uses Spring Boot externalized configuration. Most settings can be overridden through environment variables, allowing the same application image to run across local development, Docker Compose, and deployment environments.

## 1. Configuration overview

Application configuration is defined in:

```text
src/main/resources/application.properties
```

The application uses Spring Boot property placeholders in the following format:

```properties
property.name=${ENVIRONMENT_VARIABLE:default-value}
```

For example:

```properties
server.port=${SERVER_PORT:8081}
```

If `SERVER_PORT` is defined, its value is used. Otherwise, the application listens on port `8081`.

## 2. Application configuration

| Property | Environment variable | Default | Description |
|---|---|---:|---|
| `spring.application.name` | — | `distributed-traffic-control` | Spring application name |
| `server.port` | `SERVER_PORT` | `8081` | HTTP server port |
| `spring.data.redis.host` | `REDIS_HOST` | `localhost` | Redis hostname |
| `spring.data.redis.port` | `REDIS_PORT` | `6379` | Redis port |

### Example

```properties
spring.application.name=distributed-traffic-control
server.port=${SERVER_PORT:8081}

spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
```

For local development, the default Redis address is `localhost:6379`.

Inside Docker Compose, the Redis hostname is configured as `redis`, allowing application containers to communicate with the Redis service over the Compose network.

## 3. Distributed lease allocation

Lease allocation properties are managed by:

```text
allocation.AllocationProperties
```

The class uses Spring Boot's `@ConfigurationProperties(prefix = "allocation")` mechanism and validation.

| Property | Environment variable | Default | Validation |
|---|---|---:|---|
| `allocation.node-id` | `NODE_ID` | `local-node` | Must not be blank |
| `allocation.lease-duration` | `LEASE_DURATION` | `PT30S` | Must be a positive duration |
| `allocation.lease-capacity` | `LEASE_CAPACITY` | `10` | Must be at least `1` |

### Node identity

Every gateway instance should have a unique node ID.

```properties
allocation.node-id=${NODE_ID:local-node}
```

Example:

```properties
NODE_ID=gateway-1
```

In a multi-instance deployment, use a different node ID for each gateway.

For example:

| Gateway | Node ID |
|---|---|
| Gateway 1 | `gateway-1` |
| Gateway 2 | `gateway-2` |
| Gateway 3 | `gateway-3` |

Node identity is important for distributed lease ownership and coordination.

### Lease duration

```properties
allocation.lease-duration=${LEASE_DURATION:PT30S}
```

The duration uses Java's ISO-8601 `Duration` format.

Examples:

| Value | Meaning |
|---|---|
| `PT10S` | 10 seconds |
| `PT30S` | 30 seconds |
| `PT1M` | 1 minute |
| `PT5M` | 5 minutes |

The configured duration determines the lease lifetime. Lease expiration and reclamation are handled by the lease coordination implementation.

### Lease capacity

```properties
allocation.lease-capacity=${LEASE_CAPACITY:10}
```

This property controls the configured lease capacity.

The value must be at least `1`. The default is `10`.

The actual allocation and consumption of capacity are coordinated through Redis.

## 4. Redis key namespace

Redis key namespace configuration is managed by:

```text
config.RedisKeyProperties
```

Configuration:

```properties
traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
```

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `traffic-control.redis.key-namespace` | `REDIS_KEY_NAMESPACE` | `traffic-control` | Namespace used for Redis coordination keys |

Example:

```properties
REDIS_KEY_NAMESPACE=production-traffic-control
```

A namespace helps separate the application's Redis keys from keys belonging to other applications or environments sharing the same Redis deployment.

The namespace must not be blank and is subject to custom Redis namespace validation.

**Important:** Use a consistent namespace across gateway instances that participate in the same distributed coordination system. Different namespaces represent different Redis key spaces.

## 5. Global capacity bootstrap

The application registers the default global capacity during startup through:

```text
config.GlobalCapacityBootstrap
```

It implements Spring Boot's `ApplicationRunner`, so the registration runs as part of application startup.

| Property | Environment variable | Default | Description |
|---|---|---:|---|
| `allocation.bootstrap.max-attempts` | `ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS` | `5` | Maximum registration attempts |
| `allocation.bootstrap.retry-delay-ms` | `ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS` | `1000` | Delay between retries in milliseconds |

Configuration:

```properties
allocation.bootstrap.max-attempts=${ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS:5}
allocation.bootstrap.retry-delay-ms=${ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS:1000}
```

### Startup behavior

The bootstrap component:

1. Creates a global capacity key using the default traffic policy ID and resource `/api/orders`.
2. Attempts to register the policy's configured capacity with the lease coordinator.
3. Logs successful registration and returns when registration succeeds.
4. Logs a warning and retries if registration throws a runtime exception.
5. Throws an `IllegalStateException` if all attempts fail.

The default behavior is five attempts with a one-second delay between attempts.

The maximum attempt count must be at least `1`, and the retry delay cannot be negative.

If the startup thread is interrupted during the retry delay, its interrupt status is restored and startup fails.

**Operational implication:** Redis availability matters during startup because global capacity registration is part of the application initialization process.

## 6. Management endpoints

The application exposes the following Spring Boot Actuator endpoints:

```properties
management.endpoints.web.exposure.include=health,info,prometheus
```

| Endpoint | Purpose |
|---|---|
| `/actuator/health` | Application health |
| `/actuator/info` | Application information |
| `/actuator/prometheus` | Prometheus metrics |

### Health probes

```properties
management.endpoint.health.probes.enabled=true
management.endpoint.health.group.readiness.include=readinessState,redis
management.endpoint.health.show-details=never
```

The readiness health group includes:

- `readinessState`
- `redis`

This means Redis health is part of the readiness evaluation.

Health details are hidden from the endpoint response.

For deployment environments, readiness checks help prevent traffic from being routed to an instance that is not ready to serve requests.

## 7. OpenTelemetry tracing

The application uses OpenTelemetry tracing with OTLP export.

| Property | Environment variable | Default |
|---|---|---|
| `management.opentelemetry.tracing.export.otlp.endpoint` | `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` | `http://localhost:4318/v1/traces` |
| `management.tracing.sampling.probability` | `TRACING_SAMPLING_PROBABILITY` | `1.0` |

Configuration:

```properties
management.opentelemetry.tracing.export.otlp.endpoint=${OTEL_EXPORTER_OTLP_TRACES_ENDPOINT:http://localhost:4318/v1/traces}

management.tracing.sampling.probability=${TRACING_SAMPLING_PROBABILITY:1.0}
```

The default sampling probability is `1.0`, meaning all eligible traces are sampled.

For Docker Compose, the OTLP endpoint points to the Jaeger service:

```text
http://jaeger:4318/v1/traces
```

### Metrics export

```properties
management.otlp.metrics.export.enabled=false
```

Application metrics are not exported to Jaeger through the OTLP metrics exporter.

Prometheus metrics are exposed separately through `/actuator/prometheus`.

## 8. Example environment configuration

The following example illustrates a gateway instance running in a Docker-based environment:

```properties
SERVER_PORT=8081

REDIS_HOST=redis
REDIS_PORT=6379

NODE_ID=gateway-1
LEASE_DURATION=PT30S
LEASE_CAPACITY=10

REDIS_KEY_NAMESPACE=traffic-control

ALLOCATION_BOOTSTRAP_MAX_ATTEMPTS=5
ALLOCATION_BOOTSTRAP_RETRY_DELAY_MS=1000

OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://jaeger:4318/v1/traces
TRACING_SAMPLING_PROBABILITY=1.0
```

For another gateway instance, assign a different `NODE_ID` and the appropriate HTTP port.

Keep shared coordination settings consistent across gateways that belong to the same deployment.

## 9. Configuration recommendations

### Local development

- Use the default Redis address when Redis runs locally on port `6379`.
- Use a descriptive node ID when running multiple local gateway instances.
- Keep the default lease duration and capacity initially, then experiment with different values.

### Docker Compose

- Use the Compose service name `redis` as the Redis hostname.
- Use `jaeger` as the tracing collector hostname when running the provided Compose stack.
- Assign a unique node ID to every gateway container.
- Keep the Redis namespace consistent across gateway containers.

### Production deployments

- Assign unique, stable node identities to gateway instances.
- Keep the Redis namespace consistent across all participating instances.
- Select lease duration and capacity based on workload and operational requirements.
- Configure an appropriate tracing sampling probability for the expected traffic volume.
- Ensure Redis is reachable before the application completes startup.
- Avoid exposing unnecessary management endpoints publicly.
- Manage sensitive deployment configuration through an appropriate secrets-management mechanism.

## 10. Configuration source

The primary configuration is maintained in:

```text
src/main/resources/application.properties
```

The corresponding Java configuration classes are:

```text
allocation/AllocationProperties.java
config/RedisKeyProperties.java
config/GlobalCapacityBootstrap.java
```

These classes define typed configuration, validation, and startup initialization behavior.