# Troubleshooting Guide

This guide covers common problems when building or integrating the v2.0.0 library in a Spring Boot application.

## 1. Maven cannot resolve the starter

**Symptoms**

- Maven reports that an `io.github.yashdotdev13` artifact cannot be found.
- The consumer application fails during dependency resolution.

**Checks**

1. Confirm that the required v2.0.0 modules are present in the checkout.
2. From the repository root, run:

   ```powershell
   .\mvnw.cmd clean install
   ```

3. Confirm the build completed successfully and installed the artifacts into the local Maven repository.
4. Re-run dependency resolution in the consumer project.

Public Maven repository publication has not been confirmed. Do not assume that the v2.0.0 coordinates can already be resolved from Maven Central.

## 2. Spring Boot does not provide TrafficControlService

**Symptoms**

- The application fails to inject `TrafficControlService`.
- No matching bean is available in the application context.

**Checks**

- Confirm that the application includes one of the supported Spring Boot starter artifacts.
- Confirm that the starter version matches the library modules installed or published for the application.
- Check that the relevant auto-configuration is present on the runtime classpath.
- Check whether the application has defined custom beans that cause the default auto-configuration to back off.

See the [Installation Guide](../getting-started/installation.md) and [Quick Start](../getting-started/quick-start.md).

## 3. Redis connection failures

**Symptoms**

- The application cannot connect to Redis.
- Redis-backed policy or lease operations fail.

**Checks**

- Confirm Redis is running and reachable from the consumer application.
- Verify `spring.data.redis.host` and `spring.data.redis.port`.
- If the application runs in Docker, use the Redis service hostname rather than `localhost` unless Redis is in the same container.
- Verify credentials, TLS, firewall rules, and network policy where applicable.
- Inspect the consumer application's logs for the underlying connection exception.

A successful connection from the developer host does not prove that a containerized application can reach Redis.

## 4. State is not shared between application instances

The base starter uses local in-memory implementations. Their state is scoped to an application process and is not shared across instances.

For shared policy storage and Redis-backed lease coordination, use the Redis starter and configure all participating instances to use the same Redis deployment and namespace.

Each instance participating in lease allocation should use a distinct `allocation.node-id`.

## 5. Requests are rejected unexpectedly

A `REJECTED` decision can be a normal traffic-control result rather than an application error.

Check:

- Whether a policy is registered for the requested resource or applicable scope.
- Whether the policy is active.
- The configured capacity, refill rate, and window duration.
- Whether the subject and resource values match the policy registration.
- The decision's status, reason, and remaining-capacity information.

Use the [API Reference](../reference/api.md) for the core request and decision types.

## 6. Redis keys are not using the expected namespace

Check `traffic-control.redis.key-namespace` and the key layout documented in [Redis Operations](../operations/redis-operations.md).

**Implementation limitation:** the current v2 token-bucket path in `RedisLeaseCoordinator` uses a hardcoded `traffic-control:token-bucket:` prefix rather than the configured key builder namespace. Changing the namespace property therefore does not currently change those token-bucket keys.

## 7. Redis failure strategy does not behave as expected

The `traffic-control.failure-handling.redis-strategy` property declares `FAIL_OPEN` and `FAIL_CLOSED` values. The current v2 runtime does not implement automatic fallback behavior based on this setting.

Do not treat the property as a working failover switch. Handle Redis availability and application-level failure policy explicitly until runtime support is implemented.

## 8. Lease capacity is not immediately reclaimed

Lease allocation is time-bounded. If an application instance terminates without releasing its lease, unused capacity can remain unavailable until the lease expires and the coordinator reclaims it.

The API supports explicit release through `CapacityAllocator.releaseAll()`, but v2 auto-configuration does not guarantee that this method is invoked automatically during shutdown. If prompt release is required, invoke it from application-owned lifecycle code.

See [Lease Lifecycle](../architecture/lease-lifecycle.md) and [Graceful Shutdown](../operations/graceful-shutdown.md).

## 9. Where to look next

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Deployment](deployment.md)
- [Monitoring](monitoring.md)
- [Redis Operations](../operations/redis-operations.md)
