# Deployment Guide

This guide explains how to deploy an application that integrates Distributed Traffic Control v2.

Distributed Traffic Control v2 is a library integrated into an existing Spring Boot application. It is not a standalone gateway that must be deployed as a separate service. The consumer application owns its runtime, HTTP endpoints, infrastructure, deployment topology, and operational lifecycle.

The library provides local in-memory coordination or Redis-backed coordination through Spring Boot starters. Choose the deployment model that matches the application's requirements.

## 1. Deployment model

The library runs inside the consumer application's process.

### Local in-memory coordination

Use the base starter when instance-local state is sufficient.

```mermaid
flowchart TB
    Client[Application Traffic] --> App[Consumer Spring Boot Application]
    App --> Starter[Distributed Traffic Control Starter]
    Starter --> Core[Traffic Control Core]
    Core --> Local[In-memory Policy and Coordination Components]
```

Each application instance has its own in-memory state. Multiple instances do not share quota or policy state through this mode.

### Redis-backed coordination

Use the Redis starter when multiple application instances need shared Redis-backed coordination.

```mermaid
flowchart TB
    Client[Application Traffic] --> LB[Consumer-owned Load Balancer]
    LB --> App1[Consumer App Instance 1]
    LB --> App2[Consumer App Instance 2]
    LB --> App3[Consumer App Instance N]
    App1 --> Redis[(Redis)]
    App2 --> Redis
    App3 --> Redis
```

Each consumer instance embeds the library. The Redis deployment is an external dependency shared by the instances. The library does not provision the load balancer, application instances, containers, or Redis infrastructure.

## 2. Select the starter

Choose the dependency based on the integration you need:

| Starter | Use |
|---|---|
| `distributed-traffic-control-spring-boot-starter` | Base integration with local in-memory implementations |
| `distributed-traffic-control-spring-boot-starter-redis` | Redis-backed coordination and policy storage |
| `distributed-traffic-control-spring-boot-starter-web` | Optional Spring MVC integration |

Use the Redis starter when shared Redis-backed state is required. Do not add multiple starters without checking their dependency composition; the Redis starter already builds on the base starter.

The v2 artifacts use group ID `io.github.yashdotdev13` and version `2.0.0`. Confirm that the artifacts are available in the Maven repository configured by your application. If they have not been published to a repository accessible to your build, build and install the project locally first:

```powershell
.\mvnw.cmd clean install
```

Then add the appropriate dependency to the consumer application's `pom.xml`. See [Installation](../getting-started/installation.md) for dependency examples.

## 3. Configure the consumer application

### Base/local mode

For local in-memory coordination, add the base starter and configure the application as required by its own runtime. No Redis service is required for this mode.

Remember that state is local to the process. If the application is deployed with multiple replicas, each replica has its own in-memory coordination state.

### Redis-backed mode

For Redis-backed coordination, configure the consumer application's Spring Boot Redis connection and the library's Redis and allocation properties.

Example:

```properties
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}

allocation.node-id=${NODE_ID:local-node}
allocation.lease-duration=${LEASE_DURATION:30s}
allocation.lease-capacity=${LEASE_CAPACITY:10}

traffic-control.redis.key-namespace=${REDIS_KEY_NAMESPACE:traffic-control}
traffic-control.failure-handling.redis-strategy=${REDIS_FAILURE_STRATEGY:FAIL_CLOSED}
```

Set a distinct `allocation.node-id` for each running application instance. Use a namespace that isolates this application and environment from other Redis users.

The `spring.data.redis.*` values are Spring Boot Redis connection settings. The `allocation.*` values configure lease allocation. The `traffic-control.*` values configure Redis integration behavior.

**Runtime limitation:** `FAIL_OPEN` and `FAIL_CLOSED` are declared configuration values, but the current v2 runtime does not implement automatic fallback behavior based on this setting. Do not rely on this property as a guarantee of behavior during Redis outages.

See [Configuration](../getting-started/configuration.md) for the property reference.

## 4. Prepare Redis

When using the Redis starter, provide a Redis deployment reachable from every consumer application instance.

Before deploying, verify:

- Redis is reachable from the application network.
- Authentication and access controls are configured for the environment.
- TLS is enabled where required.
- Redis access is restricted to authorized application workloads.
- Memory capacity and connection limits are appropriate for the expected workload.
- Monitoring and recovery procedures are in place.
- The configured key namespace is unique to the application/environment.

The library uses Redis for shared coordination and policy storage in the Redis integration. It does not configure Redis replication, automatic failover, backups, encryption, or access control.

Redis Lua scripts provide atomic execution of the operations they implement, but atomicity is not a guarantee of Redis high availability or durability. Those properties depend on the Redis deployment.

See [Redis Operations](../operations/redis-operations.md).

## 5. Integrate with the application

After adding the selected starter, use the auto-configured `TrafficControlService` in application code and manage policies through the configured `PolicyStore`.

A simplified integration shape is:

```java
@Service
public class RequestAdmissionService {

    private final TrafficControlService trafficControlService;

    public RequestAdmissionService(TrafficControlService trafficControlService) {
        this.trafficControlService = trafficControlService;
    }

    public TrafficDecision evaluate(TrafficRequest request) {
        return trafficControlService.evaluate(request);
    }
}
```

The consumer application is responsible for creating the appropriate `TrafficRequest`, registering policies, and deciding how to translate a `TrafficDecision` into its own HTTP or application response.

Do not assume that adding a starter automatically creates the application's business-specific policies or HTTP endpoints. See [Quick Start](../getting-started/quick-start.md) for a complete integration example.

## 6. Deploy the consumer application

Deploy the consumer application using the platform already used by your team, such as a VM, container platform, Kubernetes, or a managed application service.

The deployment should:

- [ ] Build the application with the intended v2 starter dependency.
- [ ] Use a reviewed and reproducible application build.
- [ ] Package the consumer application as required by its platform.
- [ ] Inject environment-specific configuration at runtime.
- [ ] Keep secrets out of source control and container images.
- [ ] Configure CPU and memory requests/limits where supported.
- [ ] Configure application health checks using endpoints provided by the consumer application.
- [ ] Configure rolling deployment and rollback behavior.
- [ ] Ensure application instances can reach Redis when using Redis-backed coordination.
- [ ] Assign a unique node ID to every Redis-coordinated instance.
- [ ] Validate the integration after deployment.

The library does not impose a specific application port, health endpoint, load balancer, container image, or cloud provider. Configure those according to the consumer application's own framework and deployment platform.

## 7. Multi-instance deployment considerations

When deploying multiple consumer instances:

### With local in-memory coordination

Each instance maintains local state. Requests routed to different instances may therefore be evaluated against different local state. Do not use this mode when the requirement is a shared global quota across replicas.

### With Redis-backed coordination

All participating instances should use the same intended Redis deployment and compatible library configuration.

- [ ] Configure a unique node ID per instance.
- [ ] Keep the Redis namespace consistent across instances in the same environment.
- [ ] Ensure all instances use compatible policy definitions and capacity configuration.
- [ ] Test concurrent requests across instances.
- [ ] Validate behavior when an instance stops or restarts.
- [ ] Validate Redis outage and recovery behavior.

A shared Redis dependency does not remove the need to design Redis availability, application scaling, load balancing, and failure handling.

## 8. Lease lifecycle and application shutdown

The Redis-backed coordination implementation supports lease acquisition, consumption, renewal, and release. However, the allocator does not automatically schedule lease renewal.

Expired lease reclamation occurs during a subsequent acquisition or an explicit recovery call; the project does not currently provide a dedicated background expiry worker.

If explicit release of unused capacity during application shutdown is required, the consumer application must own that lifecycle integration and invoke `CapacityAllocator.releaseAll()`. The v2 starter does not automatically register a shutdown handler for this call.

Treat explicit release as best-effort cleanup. Forced termination or Redis unavailability can prevent successful release, so expiry-based recovery remains important.

See [Lease Lifecycle](../architecture/lease-lifecycle.md) and [Graceful Shutdown](../operations/graceful-shutdown.md).

## 9. Observability and operations

Instrument and operate the consumer application as a whole.

- [ ] Monitor application health and request errors.
- [ ] Monitor traffic-control decision behavior and latency.
- [ ] Distinguish a traffic-control rejection from an HTTP transport or application failure.
- [ ] Monitor Redis availability and latency when using the Redis starter.
- [ ] Configure dashboards and alerts for the metrics actually exposed by the integrated application.
- [ ] Review logs and traces for sensitive identifiers or request data.
- [ ] Test monitoring and alerting during failure scenarios.

The core and integration modules use Micrometer observation support where implemented. Confirm the actual metrics and observation names in the deployed application; do not assume that a particular monitoring stack or dashboard is installed by the library.

See [Monitoring](monitoring.md).

## 10. Deployment validation

Before considering the deployment ready, validate the integration in the target environment.

| Check | Expected validation |
|---|---|
| Dependency resolution | Consumer build resolves the intended v2 starter |
| Application startup | Spring Boot application starts with the selected starter |
| Service integration | Application can invoke `TrafficControlService` |
| Policy setup | Required policies are registered and retrievable |
| Local mode | Instance-local behavior is understood and tested |
| Redis mode | All instances connect to the intended Redis deployment |
| Multi-instance mode | Concurrent decisions behave as expected across instances |
| Lease lifecycle | Acquisition, consumption, release, and expiry behavior are tested |
| Shutdown | Application-owned cleanup is tested if configured |
| Failure behavior | Redis and application-instance failures are tested |
| Observability | Application and relevant dependency signals are visible |
| Rollback | Application can be rolled back to a known working build |

For a broader list of operational checks, see [Production Checklist](../operations/production-checklist.md).

## 11. Historical AWS deployment reference

The repository previously documented an AWS deployment of the legacy gateway application using EC2 instances, an Application Load Balancer, Amazon ECR, and a single-node ElastiCache Redis deployment.

That deployment is historical reference material for the earlier application architecture. It is **not** a deployment procedure for the v2 library and should not be interpreted as a validated v2 consumer deployment.

In particular:

- The v2 library is embedded in a consumer Spring Boot application; it is not deployed as three standalone gateway instances.
- The legacy EC2 bootstrap scripts and gateway-specific environment variables are not required to integrate the v2 library.
- The legacy deployment's ALB routes and HTTP API endpoints are not defined by the v2 library.
- The historical single-node Redis setup does not demonstrate Redis high availability or failover.

If reusing infrastructure ideas from that experiment, adapt and validate them for the consumer application's actual runtime and the selected v2 starter. Do not run legacy deployment or cleanup scripts without reviewing their effects on the target AWS account.

## Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Lease Lifecycle](../architecture/lease-lifecycle.md)
- [Monitoring](monitoring.md)
- [Redis Operations](../operations/redis-operations.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Production Checklist](../operations/production-checklist.md)
