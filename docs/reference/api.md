# REST API Reference

This document describes the REST endpoints exposed by Distributed Traffic Control.

The API is organized into two main areas:

- **Traffic Evaluation API** — evaluates incoming requests and returns an `ALLOWED` or `REJECTED` decision.
- **Policy Management API** — creates, retrieves, updates, removes, activates, and deactivates traffic policies.

## 1. Base URL

For a local Docker Compose deployment, the gateway instances are available at:

| Gateway | Base URL |
|---|---|
| Gateway 1 | `http://localhost:8081` |
| Gateway 2 | `http://localhost:8082` |
| Gateway 3 | `http://localhost:8083` |

The examples in this document use Gateway 1.

```text
http://localhost:8081
```

## 2. API summary

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/v1/traffic/evaluate` | Evaluate a traffic request |
| `POST` | `/api/v1/policies` | Create a policy |
| `GET` | `/api/v1/policies` | Retrieve all policies |
| `GET` | `/api/v1/policies?resource=...` | Retrieve a policy by resource |
| `PUT` | `/api/v1/policies?resource=...` | Update a policy |
| `DELETE` | `/api/v1/policies?resource=...` | Remove a policy |
| `POST` | `/api/v1/policies/activate?resource=...` | Activate a policy |
| `POST` | `/api/v1/policies/deactivate?resource=...` | Deactivate a policy |

## 3. Traffic Evaluation API

### Evaluate a traffic request

Evaluates an incoming request against the applicable traffic policy.

<badge color="success">POST</badge> `/api/v1/traffic/evaluate`

**Request headers**

```http
Content-Type: application/json
```

**Request body**

```json
{
  "requestId": "request-001",
  "subject": {
    "subjectId": "user-123",
    "type": "USER"
  },
  "resource": "/api/orders",
  "requestedAt": "2026-12-07T10:30:00Z"
}
```

**Request fields**

| Field | Type | Description |
|---|---|---|
| `requestId` | String | Identifier for the incoming request |
| `subject` | Object | Identity associated with the request |
| `subject.subjectId` | String | Subject identifier |
| `subject.type` | Enum | Subject category |
| `resource` | String | Resource being accessed |
| `requestedAt` | Instant | Request timestamp |

The subject type is represented by the project's `TrafficSubjectType` enum. Examples used by the project include:

- `USER`
- `API_KEY`
- `IP_ADDRESS`
- `TENANT`

**Successful evaluation response**

```json
{
  "status": "ALLOWED",
  "reason": "Request permitted",
  "remainingCapacity": 9
}
```

The response contains:

| Field | Type | Description |
|---|---|---|
| `status` | Enum | `ALLOWED` or `REJECTED` |
| `reason` | String | Explanation of the traffic decision |
| `remainingCapacity` | Long | Remaining capacity reported by the decision engine |

The example response is illustrative. The actual reason and remaining capacity depend on the selected policy and current quota state.

**Important:** An HTTP `200 OK` response does not necessarily mean the request was allowed. A valid evaluation can return `REJECTED` as its decision status.

### PowerShell example

```powershell
$body = @{
    requestId = "request-001"
    subject = @{
        subjectId = "user-123"
        type = "USER"
    }
    resource = "/api/orders"
    requestedAt = [DateTime]::UtcNow.ToString("o")
} | ConvertTo-Json -Depth 5

$response = Invoke-RestMethod `
    -Uri "http://localhost:8081/api/v1/traffic/evaluate" `
    -Method Post `
    -ContentType "application/json" `
    -Body $body

$response
```

### cURL example

```bash
curl -X POST http://localhost:8081/api/v1/traffic/evaluate \
  -H "Content-Type: application/json" \
  -d '{
    "requestId": "request-001",
    "subject": {
      "subjectId": "user-123",
      "type": "USER"
    },
    "resource": "/api/orders",
    "requestedAt": "2026-12-07T10:30:00Z"
  }'
```

## 4. Policy Management API

Policy management endpoints operate on policies associated with a resource.

The policy API uses the following policy types:

| Policy type | Description |
|---|---|
| `TOKEN_BUCKET` | Token bucket traffic-control policy |
| `FIXED_WINDOW` | Fixed-window traffic-control policy |
| `SLIDING_WINDOW` | Sliding-window traffic-control policy |

Policy status values include:

- `ACTIVE`
- `INACTIVE`

### 4.1 Create a policy

<badge color="success">POST</badge> `/api/v1/policies`

Registers a policy for the resource specified in the request body.

**Request body**

```json
{
  "policyId": "orders-policy",
  "name": "Orders Rate Limit",
  "type": "TOKEN_BUCKET",
  "status": "ACTIVE",
  "capacity": 100,
  "refillRate": 10,
  "windowDuration": "PT1M",
  "createdAt": "2026-12-07T10:30:00Z",
  "resource": "/api/orders"
}
```

**Request fields**

| Field | Type | Validation / description |
|---|---|---|
| `policyId` | String | Required, non-blank |
| `name` | String | Required, non-blank |
| `type` | Enum | Required policy type |
| `status` | Enum | Required policy status |
| `capacity` | Long | Minimum value 1 |
| `refillRate` | Long | Minimum value 1 |
| `windowDuration` | Duration | Optional duration |
| `createdAt` | Instant | Required creation timestamp |
| `resource` | String | Required, non-blank resource |

`windowDuration` is optional in the request DTO. Its relevance depends on the selected policy type.

**Response**

Returns a `PolicyResponse` containing:

```json
{
  "policyId": "orders-policy",
  "name": "Orders Rate Limit",
  "type": "TOKEN_BUCKET",
  "status": "ACTIVE",
  "capacity": 100,
  "refillRate": 10,
  "windowDuration": "PT1M",
  "createdAt": "2026-12-07T10:30:00Z",
  "resource": "/api/orders"
}
```

The controller returns HTTP `200 OK` after successful registration.

### 4.2 Retrieve policies

<badge color="info">GET</badge> `/api/v1/policies`

Retrieves all registered policy records.

```bash
curl http://localhost:8081/api/v1/policies
```

The response is a JSON array of `PolicyResponse` objects.

**Retrieve a policy for a specific resource**

<badge color="info">GET</badge> `/api/v1/policies?resource=/api/orders`

```bash
curl "http://localhost:8081/api/v1/policies?resource=%2Fapi%2Forders"
```

When a resource is supplied:

- HTTP `200 OK` is returned if the policy is found.
- HTTP `404 Not Found` is returned if no policy is found for that resource.

### 4.3 Update a policy

<badge color="warning">PUT</badge> `/api/v1/policies?resource=/api/orders`

Updates the policy associated with the specified resource.

The resource is passed as a query parameter, and the updated policy is supplied in the request body.

```bash
curl -X PUT "http://localhost:8081/api/v1/policies?resource=%2Fapi%2Forders" \
  -H "Content-Type: application/json" \
  -d '{
    "policyId": "orders-policy",
    "name": "Updated Orders Rate Limit",
    "type": "TOKEN_BUCKET",
    "status": "ACTIVE",
    "capacity": 200,
    "refillRate": 20,
    "windowDuration": "PT1M",
    "createdAt": "2026-12-07T10:30:00Z",
    "resource": "/api/orders"
  }'
```

The controller returns the updated `PolicyResponse` with HTTP `200 OK` when the operation succeeds.

### 4.4 Remove a policy

<badge color="danger">DELETE</badge> `/api/v1/policies?resource=/api/orders`

Removes the policy associated with the specified resource.

```bash
curl -X DELETE \
  "http://localhost:8081/api/v1/policies?resource=%2Fapi%2Forders"
```

The controller returns HTTP `204 No Content` after the removal operation.

### 4.5 Activate a policy

<badge color="success">POST</badge> `/api/v1/policies/activate?resource=/api/orders`

Activates the policy associated with the specified resource.

```bash
curl -X POST \
  "http://localhost:8081/api/v1/policies/activate?resource=%2Fapi%2Forders"
```

The controller:

- Returns the updated policy with HTTP `200 OK` when successful.
- Returns HTTP `400 Bad Request` when the resource is blank.
- Returns HTTP `404 Not Found` when the policy does not exist.

### 4.6 Deactivate a policy

<badge color="warning">POST</badge> `/api/v1/policies/deactivate?resource=/api/orders`

Deactivates the policy associated with the specified resource.

```bash
curl -X POST \
  "http://localhost:8081/api/v1/policies/deactivate?resource=%2Fapi%2Forders"
```

The controller:

- Returns the updated policy with HTTP `200 OK` when successful.
- Returns HTTP `400 Bad Request` when the resource is blank.
- Returns HTTP `404 Not Found` when the policy does not exist.

## 5. Policy response structure

Policy management operations return a `PolicyResponse` with these fields:

| Field | Type |
|---|---|
| `policyId` | String |
| `name` | String |
| `type` | `TrafficPolicyType` |
| `status` | `PolicyStatus` |
| `capacity` | Long |
| `refillRate` | Long |
| `windowDuration` | Duration |
| `createdAt` | Instant |
| `resource` | String |

## 6. Health and monitoring endpoints

The application also exposes Spring Boot Actuator endpoints.

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/actuator/health` | Application health |
| `GET` | `/actuator/prometheus` | Prometheus metrics |
| `GET` | `/actuator/info` | Application information |

The configured readiness health group includes the application readiness state and Redis health.

For additional details, see the [Monitoring Guide](../guides/monitoring.md).

## 7. API implementation

The REST API is implemented in the following classes:

| Class | Responsibility |
|---|---|
| `TrafficController` | Traffic evaluation endpoint |
| `TrafficEvaluationRequest` | Traffic evaluation request DTO |
| `TrafficSubjectRequest` | Subject information DTO |
| `TrafficEvaluationResponse` | Traffic evaluation response DTO |
| `PolicyController` | Policy management endpoints |
| `PolicyCreateRequest` | Policy creation and update request DTO |
| `PolicyResponse` | Policy response DTO |

The controllers delegate business operations to the traffic-control service and policy-management service rather than implementing quota logic directly.

## 8. Related documentation

- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Components](../architecture/components.md)
- [Distributed Coordination](../architecture/distributed-coordination.md)
- [Monitoring](../guides/monitoring.md)
- [Troubleshooting](../guides/troubleshooting.md)