# Deployment Guide

This guide documents the AWS deployment architecture of Distributed Traffic Control, the deployment workflow, infrastructure configuration, and validation procedures.

The project has been deployed and validated using three Amazon EC2 gateway instances, an Application Load Balancer, and Amazon ElastiCache for Redis.

The deployment represents a validated reference environment. It should not be interpreted as a fully hardened production environment.

## 1. Deployment architecture

The application uses a distributed gateway architecture.

An Application Load Balancer distributes incoming requests across three Spring Boot gateway instances. All gateway instances communicate with a shared Redis coordination layer.

```mermaid
flowchart TB
    Client([Internet Clients])
    ALB[Application Load Balancer]

    subgraph AWS["AWS - ap-south-1"]
        subgraph GatewayLayer["Gateway Layer - Three Availability Zones"]
            G1["EC2 Gateway 1<br/>gateway-1"]
            G2["EC2 Gateway 2<br/>gateway-2"]
            G3["EC2 Gateway 3<br/>gateway-3"]
        end

        Redis[("ElastiCache<br/>Redis OSS 7.1")]
        ECR[("Amazon ECR")]
        SSM["AWS Systems Manager"]
    end

    Client --> ALB
    ALB --> G1
    ALB --> G2
    ALB --> G3

    G1 <--> Redis
    G2 <--> Redis
    G3 <--> Redis

    ECR -. Image distribution .-> G1
    ECR -. Image distribution .-> G2
    ECR -. Image distribution .-> G3

    SSM -. Instance administration .-> G1
    SSM -. Instance administration .-> G2
    SSM -. Instance administration .-> G3
```

### Main AWS components

| Component | Responsibility |
|---|---|
| Amazon EC2 | Runs the gateway application |
| Application Load Balancer | Routes incoming HTTP requests |
| Amazon ElastiCache | Provides shared Redis coordination |
| Amazon ECR | Stores the application container image |
| AWS Systems Manager | Provides instance administration without SSH |
| IAM | Grants required AWS permissions |
| Security Groups | Restrict network access |

## 2. AWS region and network topology

The validated deployment was created in:

```text
AWS Region: ap-south-1
```

The three gateway instances were distributed across Availability Zones:

| Gateway | Availability Zone |
|---|---|
| gateway-1 | ap-south-1a |
| gateway-2 | ap-south-1b |
| gateway-3 | ap-south-1c |

The deployment used the default VPC and existing networking resources, together with gateway subnets and the required routing configuration.

Spreading gateway instances across Availability Zones reduces dependence on a single gateway instance or Availability Zone.

It does not remove the Redis coordination layer as a dependency.

## 3. Container image and Amazon ECR

The application is packaged as a Docker image and stored in Amazon Elastic Container Registry.

Repository:

```text
distributed-traffic-control
```

The deployment used the `latest` image tag.

The EC2 bootstrap process authenticates with ECR using the instance's attached IAM role and pulls the application image before starting the container.

The same application image is used by all gateway instances. Node-specific configuration is injected through environment variables.

**Production recommendation:** Use immutable versioned image tags or image digests rather than relying on `latest` for controlled releases and rollbacks.

## 4. IAM and instance administration

The EC2 instances use the following IAM configuration:

```text
Instance profile:
DistributedTrafficControlEC2Profile

IAM role:
DistributedTrafficControlEC2Role
```

The role provides the permissions required for:

- Pulling images from Amazon ECR.
- Registering instances with AWS Systems Manager.
- Managing instances through Systems Manager.

The deployment uses AWS Systems Manager instead of requiring inbound SSH access.

The configured SSM VPC endpoints include:

```text
com.amazonaws.ap-south-1.ssm
com.amazonaws.ap-south-1.ssmmessages
com.amazonaws.ap-south-1.ec2messages
```

SSM was used to inspect containers, verify Redis connectivity, check application health, and perform gateway failure and recovery tests.

## 5. Security group configuration

The deployment uses separate security groups for the load balancer, gateway instances, and Redis.

| Security group | Inbound rule | Source |
|---|---|---|
| ALB | TCP 80 | `0.0.0.0/0` |
| Gateway | TCP 8081 | ALB security group |
| Redis | TCP 6379 | Gateway security group |

This creates the following communication boundaries:

```text
Internet
   |
   | TCP 80
   v
Application Load Balancer
   |
   | TCP 8081
   v
Gateway Instances
   |
   | TCP 6379
   v
ElastiCache Redis
```

Redis is not directly exposed to the public internet.

**Security note:** The validated ALB listener used HTTP on port 80. HTTPS/TLS termination was not part of this deployment configuration. A production deployment should configure HTTPS and appropriate certificate management.

## 6. Redis coordination layer

The gateway instances share an Amazon ElastiCache Redis deployment.

The validated configuration was:

| Setting | Value |
|---|---|
| Service | Amazon ElastiCache |
| Engine | Redis OSS 7.1 |
| Replication group | `distributed-traffic-control-redis` |
| Node type | `cache.t4g.micro` |
| Cluster mode | Disabled |
| Nodes | 1 |
| Port | 6379 |

The Redis endpoint is injected into each gateway through:

```text
REDIS_HOST=<ElastiCache Redis endpoint>
REDIS_PORT=6379
```

Redis provides shared state for:

- Global capacity.
- Distributed lease acquisition.
- Lease ownership.
- Lease consumption.
- Lease renewal.
- Lease release.
- Expired lease reclamation.
- Distributed token-bucket operations.

### Redis availability limitation

The validated environment uses a single Redis node as a cost-conscious demonstration setup.

It is not a Redis high-availability deployment.

For production, evaluate:

- Multi-node replication.
- Multi-AZ configuration.
- Automatic failover.
- Authentication and authorization.
- Encryption in transit.
- Encryption at rest.
- Backup and restore.
- Recovery-time and recovery-point objectives.

A multi-gateway application does not automatically become highly available if its shared coordination dependency remains a single point of failure.

## 7. EC2 gateway instances

Three EC2 instances run the same Spring Boot application image.

```text
gateway-1
gateway-2
gateway-3
```

Each instance listens on container port:

```text
8081
```

Each gateway receives a unique node identifier:

```text
NODE_ID=gateway-1
NODE_ID=gateway-2
NODE_ID=gateway-3
```

The node ID is important for lease ownership validation. It allows the coordination layer to distinguish leases acquired by different gateway instances.

Other shared configuration includes:

```text
REDIS_HOST
REDIS_PORT
LEASE_CAPACITY
LEASE_DURATION
```

Only node-specific values, such as `NODE_ID`, differ between gateway instances.

## 8. Gateway bootstrap

The repository includes a reusable EC2 bootstrap script:

```text
scripts/aws/ec2-gateway-user-data.sh
```

The script accepts deployment configuration rather than hardcoding a particular gateway instance.

Required variables include:

```text
NODE_ID
AWS_REGION
ECR_REGISTRY
ECR_REPOSITORY
REDIS_HOST
```

Optional variables include:

```text
REDIS_PORT
LEASE_CAPACITY
CONTAINER_NAME
CONTAINER_PORT
```

The bootstrap process performs the following operations:

```mermaid
flowchart TD
    A[EC2 Instance Starts] --> B[Start SSM Agent]
    B --> C[Install and Start Docker]
    C --> D[Authenticate with ECR]
    D --> E[Pull Application Image]
    E --> F[Remove Existing Container if Necessary]
    F --> G[Start Gateway Container]
    G --> H[Spring Boot Application Starts]
    H --> I[Health Check]
```

The repository also provides a PowerShell deployment helper:

```text
scripts/aws/deploy-gateway.ps1
```

Example invocation:

```powershell
.\scripts\aws\deploy-gateway.ps1 -NodeId gateway-1
```

The helper resolves deployment-specific values and generates node-specific user data.

Generated environment-specific user-data files are ignored through `.gitignore`.

Review the scripts before executing them in another AWS account or environment. They operate on real AWS infrastructure and require appropriate permissions and configuration.

## 9. Application Load Balancer

The public entry point is an internet-facing Application Load Balancer.

The validated configuration was:

| Setting | Value |
|---|---|
| Name | `distributed-traffic-control-alb` |
| Listener | HTTP :80 |
| Target group | `distributed-traffic-control-tg` |
| Target protocol | HTTP |
| Target port | 8081 |
| Health check | `/actuator/health` |
| Expected status | 200 |

The target group contains:

```text
gateway-1
gateway-2
gateway-3
```

The ALB checks the health endpoint and routes requests to healthy targets.

The request path is:

```text
Client
  |
  v
Application Load Balancer
  |
  v
Healthy EC2 Gateway
  |
  v
Traffic Decision Engine
  |
  v
Redis Coordination
```

## 10. Public API validation

The deployment was validated through the public ALB endpoint.

### Health check

```http
GET /actuator/health
```

Expected response:

```json
{
  "status": "UP"
}
```

### Traffic evaluation

```http
POST /api/v1/traffic/evaluate
```

The public API was tested through the load balancer, confirming that requests could reach a gateway and execute traffic evaluation using the shared Redis-backed coordination layer.

For the request body and response format, see [Quick Start](../getting-started/quick-start.md).

## 11. Observability deployment

The application exposes Actuator endpoints and Micrometer metrics for monitoring.

The AWS reference environment includes:

- Prometheus for metrics collection.
- Grafana for metrics visualization.

Distributed tracing is implemented using Micrometer Observation and OpenTelemetry, with Jaeger validated in the local Docker Compose environment.

Important application metrics include:

```text
traffic_control_decision_duration_seconds
traffic_control_decisions_total
traffic_control_lease_allocations_total
traffic_control_quota_exhausted_total
```

Metric labels avoid high-cardinality identifiers such as request IDs.

Prometheus was verified to scrape the gateway instances, and Grafana was used to inspect application metrics.

See [Monitoring](monitoring.md) for instrumentation, tracing configuration, and troubleshooting details.

## 12. Deployment validation

The AWS deployment was validated against the following scenarios:

| Validation | Result |
|---|---|
| ECR image published | Completed |
| EC2 IAM role configured | Completed |
| SSM access working | Completed |
| Three gateway instances running | Completed |
| Unique gateway node IDs configured | Completed |
| Redis reachable from gateways | Completed |
| Redis lease integration validated | Completed |
| ALB configured | Completed |
| All gateway targets healthy | Completed |
| Public health endpoint verified | Completed |
| Public traffic evaluation verified | Completed |
| Distributed load test completed | Completed |
| Prometheus scraping verified | Completed |
| Grafana available | Completed |
| Gateway failure tested | Completed |
| Remaining gateways continued serving traffic | Completed |
| Failed gateway recovered successfully | Completed |

### Gateway failure and recovery experiment

A controlled failure experiment was performed against the AWS deployment.

**Failure procedure:**

1. Stop `gateway-2`.
2. Wait for the ALB health check to mark the instance unavailable.
3. Send requests through the public ALB endpoint.
4. Verify that `gateway-1` and `gateway-3` continue serving traffic.
5. Restart `gateway-2`.
6. Verify its application health endpoint.
7. Confirm that the ALB target group marks all three gateways healthy again.

During the failure window, ten successive public requests were successfully processed by the surviving gateways.

The recovered gateway returned to a healthy state and rejoined the target group.

This experiment validates gateway-level failure isolation and recovery. It does not validate Redis failover or Redis high availability.

## 13. Deployment workflow

The deployment workflow can be summarized as follows:

```mermaid
flowchart TD
    A[Source Code] --> B[Maven Build]
    B --> C[Docker Image]
    C --> D[Amazon ECR]
    D --> E[EC2 Bootstrap]
    E --> F[Pull Application Image]
    F --> G[Inject Environment Configuration]
    G --> H[Start Spring Boot Gateway]
    H --> I[ALB Health Check]
    I --> J[Gateway Receives Traffic]
    J --> K[(Shared ElastiCache Redis)]
```

### Infrastructure provisioning approach

The validated AWS environment was provisioned using AWS CLI commands and deployment scripts.

The repository provides reusable gateway bootstrap and deployment automation, but the complete AWS infrastructure is not currently managed through Terraform, AWS CDK, CloudFormation, or another infrastructure-as-code solution.

For repeatable deployments, infrastructure provisioning should be automated and maintained alongside the application configuration.

The coordination path remains shared across all gateway instances:

```text
Gateway 1 ----+
              |
Gateway 2 ----+---- Redis
              |
Gateway 3 ----+
```

## 14. Production hardening recommendations

The validated deployment is a reference environment, not a claim that every production security and reliability control is already enabled.

Before using this exact deployment baseline for a high-risk production workload, consider the following improvements:

### Network and security

- Enable HTTPS at the public ingress.
- Configure appropriate certificate management.
- Review security group rules.
- Add WAF or edge protection where appropriate.
- Review administrative API authentication and authorization.

### Redis reliability

- Configure a highly available Redis topology.
- Enable replication and automatic failover.
- Configure authentication and TLS.
- Enable encryption at rest where required.
- Define backup and disaster-recovery procedures.

### Operations

- Use AWS Secrets Manager or Systems Manager Parameter Store for sensitive configuration.
- Add CloudWatch alarms and operational alerting.
- Define centralized log retention.
- Add infrastructure as code for repeatable deployments.
- Evaluate autoscaling and capacity planning.
- Establish rollback and disaster-recovery procedures.
- Perform security and container-image vulnerability assessments.

These are recommendations for future hardening, not features claimed to be present in the validated deployment.

## 15. Infrastructure cleanup

The AWS deployment creates billable infrastructure. Remove resources when the environment is no longer required.

Before deleting anything, identify which resources are dedicated to this project and which are shared with other workloads.

Examples of AWS CLI cleanup operations include:

Delete the load balancer:

```powershell
aws elbv2 delete-load-balancer `
  --load-balancer-arn <ALB_ARN> `
  --region ap-south-1
```

Delete the target group:

```powershell
aws elbv2 delete-target-group `
  --target-group-arn <TARGET_GROUP_ARN> `
  --region ap-south-1
```

Delete the ElastiCache replication group:

```powershell
aws elasticache delete-replication-group `
  --replication-group-id distributed-traffic-control-redis `
  --region ap-south-1
```

Delete the ECR repository only when the image is no longer required:

```powershell
aws ecr delete-repository `
  --repository-name distributed-traffic-control `
  --force `
  --region ap-south-1
```

Also review dedicated resources such as:

- EC2 instances.
- IAM instance profiles and roles.
- VPC endpoints.
- Security groups.
- Dedicated subnets.
- Route-table associations.

Do not delete shared VPC resources unless you have verified that no other workloads depend on them.

## 16. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Failure Handling](../architecture/failure-handling.md)
- [Monitoring](monitoring.md)
- [Benchmark and Validation](../benchmarks/benchmark-and-validation.md)
- [Graceful Shutdown](../operations/graceful-shutdown.md)
- [Production Checklist](../operations/production-checklist.md)