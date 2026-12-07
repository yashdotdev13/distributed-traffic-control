# Production Readiness Checklist

This checklist helps evaluate the operational readiness of Distributed Traffic Control before deploying it to a production environment.

It covers application configuration, Redis reliability, deployment, security, observability, performance, and failure recovery.

The project has demonstrated distributed traffic coordination across multiple gateway instances. However, the validated deployment is not a fully hardened production architecture. Review the limitations in this document before using it for production workloads.

## 1. Application configuration

- [ ] Use Java 21 or a compatible supported runtime.
- [ ] Configure a unique `NODE_ID` for every gateway instance.
- [ ] Configure the correct Redis hostname and port.
- [ ] Verify the configured Redis key namespace.
- [ ] Set an appropriate lease duration.
- [ ] Set an appropriate lease capacity.
- [ ] Review global capacity bootstrap retry settings.
- [ ] Configure the application port and health endpoints.
- [ ] Review tracing sampling probability for the expected traffic volume.
- [ ] Keep environment-specific configuration outside the application image.

Relevant configuration:

```properties
server.port=${SERVER_PORT:8081}

spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}

allocation.node-id=${NODE_ID:local-node}
allocation.lease-duration=${LEASE_DURATION:PT30S}
allocation.lease-capacity=${LEASE_CAPACITY:10}

traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
```

See [Configuration](../getting-started/configuration.md) for the complete configuration reference.

## 2. Redis readiness and reliability

Redis is a critical dependency for distributed policy and quota coordination.

- [ ] Use a managed Redis deployment or an appropriately operated Redis environment.
- [ ] Enable replication and automatic failover where required.
- [ ] Evaluate multi-AZ availability.
- [ ] Configure Redis authentication and access controls.
- [ ] Enable TLS for Redis connections.
- [ ] Enable encryption at rest where supported.
- [ ] Establish backup and recovery procedures.
- [ ] Monitor Redis memory utilization.
- [ ] Monitor connection failures and command latency.
- [ ] Validate application behavior during Redis unavailability.
- [ ] Validate recovery after Redis becomes available again.
- [ ] Understand how expired leases are reclaimed.

**Current project limitation:** The validated AWS environment used a single-node ElastiCache Redis OSS 7.1 deployment. This demonstrates shared coordination but does not demonstrate Redis high availability or automatic failover.

See [Redis Operations](redis-operations.md).

## 3. Gateway deployment

- [ ] Build the application image from a reviewed source revision.
- [ ] Use immutable image tags instead of relying on `latest`.
- [ ] Deploy multiple gateway instances where availability requires it.
- [ ] Assign a unique node ID to each instance.
- [ ] Configure the load balancer to route traffic only to healthy instances.
- [ ] Configure health checks against `/actuator/health`.
- [ ] Configure appropriate startup, readiness, and shutdown behavior.
- [ ] Set container CPU and memory limits based on measured workload.
- [ ] Configure restart policies.
- [ ] Ensure the application can reach Redis and the telemetry backend.
- [ ] Document the deployment and rollback procedure.

The project's Docker Compose environment provides three gateway instances on host ports `8081`, `8082`, and `8083`.

The AWS deployment experiment used three gateway instances behind an Application Load Balancer.

See [Deployment](../guides/deployment.md).

## 4. Network and security

- [ ] Expose only the required public application endpoints.
- [ ] Restrict Redis access to authorized application instances.
- [ ] Restrict management and monitoring endpoints.
- [ ] Use HTTPS for public application traffic.
- [ ] Use TLS for internal connections where required.
- [ ] Store credentials and secrets in a dedicated secret-management system.
- [ ] Avoid embedding credentials in Docker images or source control.
- [ ] Apply least-privilege IAM policies.
- [ ] Review security group and firewall rules.
- [ ] Keep base images and dependencies updated.
- [ ] Review application logs and telemetry for sensitive data.

The validated AWS deployment used security groups to restrict gateway access to Redis and allowed gateway traffic on port `8081` from the load balancer security group.

**Current project limitation:** The documented AWS load balancer configuration used HTTP on port `80`. HTTPS termination and TLS hardening remain necessary production considerations.

## 5. Observability and monitoring

A production deployment should make it possible to identify traffic-control failures, quota exhaustion, Redis problems, and gateway health issues.

### Application health

- [ ] Verify `/actuator/health`.
- [ ] Verify readiness behavior.
- [ ] Confirm Redis health is included in readiness.
- [ ] Restrict access to management endpoints appropriately.

### Metrics

Monitor the application's traffic-control metrics:

| Metric | Purpose |
|---|---|
| `traffic_control_decision_duration_seconds` | Decision processing duration |
| `traffic_control_decisions_total` | Traffic decisions |
| `traffic_control_lease_allocations_total` | Lease allocation activity |
| `traffic_control_quota_exhausted_total` | Quota exhaustion events |

- [ ] Configure Prometheus scraping.
- [ ] Verify that expected metrics are available.
- [ ] Build dashboards for request decisions and latency.
- [ ] Monitor lease allocation and quota exhaustion.
- [ ] Monitor Redis availability and latency.
- [ ] Configure alerts for sustained failures and abnormal behavior.
- [ ] Avoid high-cardinality metric labels.

### Distributed tracing

- [ ] Configure the OTLP endpoint.
- [ ] Verify traces appear in the tracing backend.
- [ ] Review sampling probability.
- [ ] Check important application and Redis observations.
- [ ] Avoid recording sensitive identifiers in span attributes.

The project uses Micrometer observations and OpenTelemetry instrumentation. Jaeger is included in the local Compose environment.

See [Monitoring](../guides/monitoring.md).

## 6. Lease and capacity management

Distributed leases are central to the coordination model.

- [ ] Choose lease duration based on the expected request workload.
- [ ] Choose lease capacity based on the global capacity and gateway count.
- [ ] Verify global capacity registration during application startup.
- [ ] Verify lease acquisition and consumption.
- [ ] Verify that unused capacity is returned after successful release.
- [ ] Verify expiration and reclamation behavior.
- [ ] Test insufficient global capacity.
- [ ] Test gateway termination while it holds a lease.
- [ ] Verify unique node IDs across instances.
- [ ] Understand that lease renewal is supported by the coordinator but is not automatically scheduled by the allocator.

**Important:** Expired lease reclamation currently occurs during a subsequent lease acquisition. There is no dedicated background expiration worker.

See [Lease Lifecycle](../architecture/lease-lifecycle.md).

## 7. Graceful shutdown and recovery

- [ ] Remove a gateway from incoming traffic before terminating it.
- [ ] Allow in-flight requests to drain according to deployment policy.
- [ ] Use normal application shutdown where possible.
- [ ] Verify that `ContextClosedEvent` triggers lease release.
- [ ] Verify that unused capacity returns to Redis after successful release.
- [ ] Test shutdown when Redis is unavailable.
- [ ] Test unexpected gateway termination.
- [ ] Verify that expired leases are eventually reclaimed.
- [ ] Document the recovery and restart procedure.

The application uses `CapacityAllocatorShutdownHandler` to invoke `releaseAll()` when the Spring application context closes.

This is best-effort cleanup; forced termination and Redis outages can prevent explicit release.

See [Graceful Shutdown](graceful-shutdown.md).

## 8. Performance and load testing

- [ ] Run benchmarks using a representative workload.
- [ ] Test both single-gateway and multi-gateway deployments.
- [ ] Keep the Redis starting state consistent between comparable runs.
- [ ] Record request throughput.
- [ ] Record average, median, p90, and p95 latency.
- [ ] Monitor CPU, memory, and Redis resource utilization.
- [ ] Monitor HTTP errors and rejected traffic decisions separately.
- [ ] Test quota exhaustion behavior.
- [ ] Test concurrent traffic across multiple gateways.
- [ ] Repeat tests under realistic deployment conditions.
- [ ] Keep benchmark results and environment details documented.

A traffic decision with status `REJECTED` can still be a successful HTTP evaluation. Do not treat every rejected decision as an HTTP failure.

### Existing benchmark evidence

The repository contains historical k6 benchmark results:

| Scenario | Requests | Throughput |
|---|---:|---:|
| Single gateway | 372,864 | 12,399 req/s |
| Three gateways | 128,487 | 4,273 req/s |

These results were measured in a specific test environment and are not universal performance guarantees.

The distributed benchmark also showed request-routing imbalance between gateway instances. Do not assume that adding gateways automatically produces balanced traffic.

See [Benchmark and Validation](../benchmarks/benchmark-and-validation.md).

## 9. Failure testing

Before production deployment, validate the behavior of important failure scenarios.

- [ ] Stop one gateway while traffic is being served.
- [ ] Verify that the load balancer stops routing traffic to the unhealthy instance.
- [ ] Restart the gateway and verify recovery.
- [ ] Simulate Redis unavailability.
- [ ] Verify application behavior when Redis connectivity is restored.
- [ ] Test insufficient global capacity.
- [ ] Test lease expiration and reclamation.
- [ ] Test graceful shutdown.
- [ ] Test forced gateway termination.
- [ ] Verify alerts and logs for the tested scenarios.

### Existing failure experiment

The project has validated an AWS gateway failure scenario:

1. Gateway 2 was stopped.
2. The load balancer marked the gateway unhealthy.
3. Gateway 1 and Gateway 3 served ten successive requests.
4. Gateway 2 was restarted.
5. All three gateway targets returned to a healthy state.

This validates gateway-level recovery in that experiment. It does not validate Redis failover or Redis outage recovery.

## 10. CI and release readiness

- [ ] Ensure the CI workflow passes.
- [ ] Run the complete test suite.
- [ ] Review test failures and flaky tests.
- [ ] Verify Docker image construction.
- [ ] Verify application health in the container.
- [ ] Review dependency and security updates.
- [ ] Review the changes before creating a release.
- [ ] Document the deployed source revision and image tag.
- [ ] Maintain a rollback procedure.

The repository CI workflow runs Maven verification and builds and starts the application container with Redis for a health check.

A successful CI run should be treated as one part of release validation, not as proof of production readiness.

## 11. Production readiness summary

Use this summary before approving a deployment.

| Area | Readiness requirement |
|---|---|
| Application | Configuration validated and tests passing |
| Redis | Availability, access control, and recovery reviewed |
| Gateway | Multiple healthy instances where required |
| Networking | Restricted access and HTTPS configured |
| Observability | Metrics, traces, dashboards, and alerts available |
| Capacity | Lease and quota behavior validated |
| Shutdown | Graceful release and expiration recovery tested |
| Performance | Representative load tests completed |
| Failure recovery | Gateway and Redis failure scenarios evaluated |
| CI/CD | Reproducible image and rollback process available |

## 12. Related documentation

- [Installation](../getting-started/installation.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Redis Operations](redis-operations.md)
- [Graceful Shutdown](graceful-shutdown.md)
- [Deployment](../guides/deployment.md)
- [Monitoring](../guides/monitoring.md)
- [Benchmark and Validation](../benchmarks/benchmark-and-validation.md)