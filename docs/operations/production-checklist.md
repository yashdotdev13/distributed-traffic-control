# Production Readiness Checklist

Use this checklist when integrating Distributed Traffic Control v2 into an existing Spring Boot application.

The v2 project is a modular library. It provides traffic-control APIs and local or Redis-backed implementations through Spring Boot starters; it does not require the consumer application to become a gateway or adopt the repository's legacy deployment topology.

Complete the checks that apply to the starter and coordination mode you selected. Validate behavior against your own workload and deployment environment before relying on it in production.

## 1. Dependency and application integration

- [ ] Select the starter that matches the required integration:
  - Base starter for local in-memory coordination.
  - Redis starter for Redis-backed coordination and shared state.
  - Web starter when the application needs the provided Spring MVC integration.
- [ ] Confirm the v2 artifacts are available from your configured Maven repository.
- [ ] If using locally built artifacts, run `.mvnw.cmd clean install` from the project root before resolving them in the consumer application.
- [ ] Use a supported Java 21 runtime.
- [ ] Confirm the application starts with the selected starter.
- [ ] Inject and exercise `TrafficControlService` from the application.
- [ ] Register the required policies through the configured `PolicyStore`.
- [ ] Confirm the selected policy type and capacity settings match the intended traffic-control behavior.
- [ ] Check that application-defined beans correctly replace auto-configured beans when customization is required.

See [Installation](../getting-started/installation.md), [Quick Start](../getting-started/quick-start.md), and [Configuration](../getting-started/configuration.md).

## 2. Configuration

- [ ] Configure a unique `allocation.node-id` for every application instance when using distributed Redis-backed coordination.
- [ ] Choose an appropriate lease duration.
- [ ] Choose an appropriate lease capacity for the workload and global capacity model.
- [ ] Set a deliberate Redis key namespace to avoid collisions with other applications.
- [ ] Review the configured Redis failure-handling strategy property and understand the current runtime limitation described below.
- [ ] Keep environment-specific values outside the application image and source control.
- [ ] Validate effective configuration in each deployment environment.

Example Redis-backed configuration:

```properties
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}

allocation.node-id=${NODE_ID:local-node}
allocation.lease-duration=${LEASE_DURATION:30s}
allocation.lease-capacity=${LEASE_CAPACITY:10}

traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
traffic-control.failure-handling.redis-strategy=${REDIS_FAILURE_STRATEGY:FAIL_CLOSED}
```

The first three `allocation.*` properties configure lease allocation. The `spring.data.redis.*` properties are Spring Boot Redis connection settings. The final two properties are library Redis settings.

**Implementation limitation:** `FAIL_OPEN` and `FAIL_CLOSED` are declared configuration values, but the current v2 runtime does not implement automatic fallback behavior based on this setting. Do not treat this property as a guarantee that traffic control will fail open or fail closed during Redis errors.

See [Configuration](../getting-started/configuration.md) and [Failure Handling](../architecture/failure-handling.md).

## 3. Choose and validate the coordination mode

### Local in-memory mode

- [ ] Confirm that instance-local state is acceptable for the application.
- [ ] Understand that separate application instances do not share in-memory policy and quota state.
- [ ] Validate behavior during application restarts.
- [ ] Avoid assuming that local coordination enforces one shared global quota across multiple instances.

### Redis-backed mode

- [ ] Confirm that all participating instances connect to the intended Redis deployment.
- [ ] Configure a unique node ID for each instance.
- [ ] Verify that the required global capacity is registered by the consumer application.
- [ ] Verify that policies are stored and read as expected.
- [ ] Exercise lease acquisition, consumption, release, and expiry recovery.
- [ ] Validate behavior when Redis is unavailable and when connectivity returns.
- [ ] Understand that Redis-backed coordination depends on Redis availability and the deployment's durability and failover characteristics.

Redis provides shared coordination for the configured Redis-backed components. It does not by itself guarantee high availability, durability, or zero data loss; those properties depend on the Redis deployment and its configuration.

See [Distributed Coordination](../architecture/distributed-coordination.md) and [Redis Operations](redis-operations.md).

## 4. Redis security and operations

For applications using the Redis starter:

- [ ] Use an appropriately operated Redis deployment.
- [ ] Enable authentication and restrict access to authorized application instances.
- [ ] Use TLS for Redis connections where required by the environment.
- [ ] Enable encryption at rest where supported and required.
- [ ] Monitor Redis memory, availability, connection failures, and command latency.
- [ ] Establish backup and recovery procedures appropriate to the Redis deployment.
- [ ] Validate Redis restart and failover behavior.
- [ ] Check key namespace isolation between environments and applications.
- [ ] Review Redis access and network rules.
- [ ] Test the application behavior during Redis outages.

Do not assume that the library configures Redis replication, automatic failover, backups, TLS, or access control for you.

See [Redis Operations](redis-operations.md).

## 5. Application security

- [ ] Expose only the application endpoints required by the integration.
- [ ] Protect traffic-control management or policy administration endpoints implemented by the consumer application.
- [ ] Use HTTPS for public application traffic.
- [ ] Store credentials and secrets in a dedicated secret-management system.
- [ ] Avoid embedding credentials in container images or source control.
- [ ] Apply least-privilege access to Redis and other infrastructure.
- [ ] Keep dependencies and base images updated.
- [ ] Review logs and telemetry to ensure sensitive identifiers or request data are not exposed.

The library's starter integration does not replace the consumer application's authentication, authorization, network security, or secret-management responsibilities.

## 6. Observability

- [ ] Integrate application health checks with the deployment platform.
- [ ] Monitor application errors and traffic-control decision latency.
- [ ] Monitor allowed and rejected traffic decisions separately from HTTP transport failures.
- [ ] Monitor lease allocation and quota exhaustion behavior using the metrics available in the chosen integration.
- [ ] Monitor Redis availability and latency when using the Redis starter.
- [ ] Configure dashboards and alerts for sustained errors and abnormal behavior.
- [ ] Review tracing and observation data for sensitive information.
- [ ] Validate telemetry under representative load.

The core library includes Micrometer observation integration in the relevant modules. The exact metrics and observations exposed depend on the implementation and integration in use. Confirm the names and tags from the actual runtime rather than assuming a particular dashboard schema.

## 7. Lease and capacity management

For Redis-backed distributed coordination:

- [ ] Choose lease duration based on the expected request workload.
- [ ] Choose lease capacity based on the global capacity model and number of application instances.
- [ ] Ensure the consumer application registers the required global capacity.
- [ ] Verify lease acquisition and consumption under normal traffic.
- [ ] Verify that unused capacity is returned after a successful release.
- [ ] Verify lease expiry and reclamation behavior.
- [ ] Test insufficient global capacity.
- [ ] Test concurrent traffic across multiple instances.
- [ ] Ensure node IDs are unique across participating instances.
- [ ] Understand that lease renewal is supported by the coordinator contract but is not automatically scheduled by the allocator.

**Important:** Expired Redis lease reclamation occurs during a subsequent acquisition or an explicit recovery call. The project does not currently provide a dedicated background expiry worker.

See [Lease Lifecycle](../architecture/lease-lifecycle.md).

## 8. Graceful shutdown and recovery

- [ ] Remove an instance from incoming traffic before terminating it.
- [ ] Allow in-flight requests to drain according to the deployment platform's policy.
- [ ] Use normal application shutdown where possible.
- [ ] If prompt lease release is required, register application-owned shutdown logic that invokes `CapacityAllocator.releaseAll()`.
- [ ] Log and handle cleanup failures according to the application's shutdown policy.
- [ ] Test shutdown while Redis is unavailable.
- [ ] Test unexpected process termination.
- [ ] Verify expiry recovery after a lease is not explicitly released.

**Important:** The modular v2 starter does not automatically register a Spring shutdown handler for `CapacityAllocator.releaseAll()`. The application must invoke it if explicit shutdown cleanup is required. Forced termination or Redis unavailability can prevent a successful release.

See [Graceful Shutdown](graceful-shutdown.md) and [Failure Handling](../architecture/failure-handling.md).

## 9. Performance and load testing

- [ ] Benchmark the consumer application with a representative workload.
- [ ] Test local and Redis-backed modes separately when both are relevant.
- [ ] Test single-instance and multi-instance deployments.
- [ ] Keep the Redis starting state consistent between comparable runs.
- [ ] Record throughput and latency percentiles.
- [ ] Monitor CPU, memory, and Redis resource utilization.
- [ ] Monitor HTTP errors separately from traffic-control rejections.
- [ ] Test quota exhaustion and concurrent consumption.
- [ ] Repeat tests under realistic network and deployment conditions.
- [ ] Record the environment, configuration, and source revision alongside benchmark results.

Do not treat historical benchmark numbers from the repository's legacy application as performance guarantees for a consumer application using the v2 library. Results depend on the application, workload, infrastructure, Redis configuration, and selected algorithms.

## 10. Failure testing

Before production use, validate the failure modes relevant to the selected integration:

- [ ] Stop one application instance while traffic is being served.
- [ ] Verify the deployment platform stops routing traffic to an unhealthy instance.
- [ ] Restart the instance and verify recovery.
- [ ] Simulate Redis unavailability when using the Redis starter.
- [ ] Verify behavior when Redis connectivity is restored.
- [ ] Test insufficient global capacity.
- [ ] Test lease expiry and reclamation.
- [ ] Test explicit lease release during graceful shutdown.
- [ ] Test forced process termination.
- [ ] Verify that application logs and monitoring make failures visible.

The library does not manage load-balancer registration, HTTP request draining, Redis failover, or deployment orchestration. Validate those responsibilities in the consumer application's infrastructure.

## 11. CI and release readiness

- [ ] Ensure the consumer application's CI workflow passes.
- [ ] Run the complete test suite.
- [ ] Include tests for the selected starter and custom configuration.
- [ ] Test Redis-backed integration with a real Redis test instance or an appropriate integration-test environment.
- [ ] Review dependency and security updates.
- [ ] Build reproducible application artifacts and container images.
- [ ] Record the library version and application source revision used for the release.
- [ ] Document deployment, rollback, and Redis recovery procedures.
- [ ] Confirm that the exact library artifacts are available from the repository used by the build.

A successful CI run is one part of release validation, not proof of production readiness.

## 12. Production readiness summary

| Area | Readiness requirement |
|---|---|
| Integration | Correct starter selected and consumer tests passing |
| Configuration | Node IDs, lease settings, and Redis namespace validated |
| Coordination | Local or Redis-backed behavior understood and tested |
| Redis | Access control, availability, and recovery reviewed when applicable |
| Security | Consumer endpoints, secrets, and infrastructure access protected |
| Observability | Application behavior and relevant dependencies monitored |
| Capacity | Policy, lease, and quota behavior validated |
| Shutdown | Explicit cleanup and expiry recovery understood |
| Performance | Representative consumer workload tested |
| Failure recovery | Relevant application and Redis failure scenarios evaluated |
| CI/CD | Reproducible build, version tracking, and rollback process available |

## Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Redis Operations](redis-operations.md)
- [Graceful Shutdown](graceful-shutdown.md)
