# Core API Reference

Version 2.0.0 is a reusable library. Its primary integration surface is the Java API exposed to a consuming Spring Boot application, not a separately deployed gateway REST service.

The optional web starter adds Spring MVC integration to the consumer application. Any HTTP endpoints exposed by an example or consumer application are owned by that application and are not a universal REST contract of the library.

## Traffic evaluation

The main entry point is `TrafficControlService`:

```java
TrafficDecision evaluate(TrafficRequest request);
```

A consumer application can inject the auto-configured service:

```java
@Service
public class OrderTrafficGuard {

    private final TrafficControlService trafficControlService;

    public OrderTrafficGuard(TrafficControlService trafficControlService) {
        this.trafficControlService = trafficControlService;
    }

    public TrafficDecision evaluate(String userId) {
        TrafficSubject subject = new TrafficSubject(userId, TrafficSubjectType.USER);
        TrafficRequest request = new TrafficRequest(
                "request-001",
                subject,
                "/api/orders",
                Instant.now()
        );
        return trafficControlService.evaluate(request);
    }
}
```

The example shows the core API shape. Applications should provide request identifiers and timestamps appropriate to their own request lifecycle.

### TrafficRequest

The core request model supports these constructors:

- `TrafficRequest(String requestId, TrafficSubject subject, String resource, Instant requestedAt)`
- `TrafficRequest(String requestId, TrafficSubject subject, String tenantId, String resource, Instant requestedAt)`

| Field | Meaning |
|---|---|
| `requestId` | Identifier for the request being evaluated |
| `subject` | Identity to which the traffic policy applies |
| `tenantId` | Optional tenant context |
| `resource` | Resource being accessed |
| `requestedAt` | Request timestamp |

### TrafficSubject

Create a subject using `TrafficSubject(String subjectId, TrafficSubjectType type)`.

Supported subject types are:

- `USER`
- `API_KEY`
- `IP_ADDRESS`
- `TENANT`

### TrafficDecision

The decision exposes:

| Method | Meaning |
|---|---|
| `getStatus()` | Decision status: `ALLOWED` or `REJECTED` |
| `isAllowed()` | Whether the request is allowed |
| `getReason()` | Decision explanation |
| `getRemainingCapacity()` | Remaining capacity reported by the decision |

## Policy management

Policies are managed through the `PolicyStore` abstraction. The configured implementation depends on the selected starter:

- The base starter uses local in-memory policy storage.
- The Redis starter configures Redis-backed policy storage.

The store supports registering, finding, listing, removing, and setting a default policy. It also provides scope-based policy operations and compare-and-set update operations.

The `TrafficPolicy` model includes a policy ID, name, policy type, status, capacity, refill rate, optional window duration, creation time, and version.

Supported policy types:

- `TOKEN_BUCKET`
- `FIXED_WINDOW`
- `SLIDING_WINDOW`

Policy status values:

- `ACTIVE`
- `INACTIVE`

Register policies using the `PolicyStore` bean supplied by the selected configuration. Do not assume the library exposes the old gateway policy-management HTTP endpoints.

## Starter selection

| Artifact | Purpose |
|---|---|
| `distributed-traffic-control-spring-boot-starter` | Core API with local in-memory implementations |
| `distributed-traffic-control-spring-boot-starter-redis` | Core API with Redis-backed coordination and policy storage |
| `distributed-traffic-control-spring-boot-starter-web` | Optional Spring MVC integration |

See the [Installation Guide](../getting-started/installation.md) for dependency coordinates and the [Quick Start](../getting-started/quick-start.md) for a working consumer example.

## Example-owned HTTP endpoints

The `spring-boot-autoconfiguration-consumer` example exposes an endpoint at `POST /api/traffic/check`. This endpoint demonstrates how an application can wrap the library API in its own HTTP interface. Its request and response contract is documented in the example's README and should not be treated as a library-wide endpoint.

## Related documentation

- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Components](../architecture/components.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Monitoring](../guides/monitoring.md)
