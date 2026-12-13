 <div align="center">

# ⚡ Distributed Traffic Control

### Globally coordinated traffic control for distributed systems

<p align="center">
  <strong>
    A distributed traffic-control platform built with Java 21 and Spring Boot,
    using Redis-backed leases, atomic coordination, and bounded capacity allocation
    to enforce shared global limits across multiple application instances.
  </strong>
</p>

<p align="center">
  <a href="https://github.com/yashdotdev13/distributed-traffic-control/actions/workflows/ci.yml">
    <img src="https://github.com/yashdotdev13/distributed-traffic-control/actions/workflows/ci.yml/badge.svg" alt="CI">
  </a>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control">
    <img src="https://img.shields.io/github/stars/yashdotdev13/distributed-traffic-control?style=flat-square&logo=github&label=Stars" alt="GitHub Stars">
  </a>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control/issues">
    <img src="https://img.shields.io/github/issues/yashdotdev13/distributed-traffic-control?style=flat-square&logo=github&label=Open%20Issues" alt="Open Issues">
  </a>
  <a href="https://github.com/yashdotdev13/distributed-traffic-control/commits/main">
    <img src="https://img.shields.io/github/last-commit/yashdotdev13/distributed-traffic-control?style=flat-square&logo=git&label=Last%20Commit" alt="Last Commit">
  </a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-21-orange?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white" alt="Redis">
  <img src="https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker Compose">
  <img src="https://img.shields.io/badge/AWS-ECR%20%7C%20EC2%20%7C%20ALB%20%7C%20ElastiCache-232F3E?style=flat-square&logo=amazonaws&logoColor=white" alt="AWS">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Prometheus-E6522C?style=flat-square&logo=prometheus&logoColor=white" alt="Prometheus">
  <img src="https://img.shields.io/badge/Grafana-F46800?style=flat-square&logo=grafana&logoColor=white" alt="Grafana">
  <img src="https://img.shields.io/badge/Testcontainers-2496ED?style=flat-square&logo=testcontainers&logoColor=white" alt="Testcontainers">
  <img src="https://img.shields.io/badge/k6-7D64FF?style=flat-square&logo=k6&logoColor=white" alt="k6">
</p>

<p align="center">
  <a href="#-overview">Overview</a>
  ·
  <a href="#-architecture">Architecture</a>
  ·
  <a href="#-features">Features</a>
  ·
  <a href="#-quick-start">Quick Start</a>
  ·
  <a href="#-documentation">Documentation</a>
  ·
  <a href="#-validation">Validation</a>
</p>

</div>

---

## Overview

**Globally coordinated traffic control for distributed systems.**

Distributed Traffic Control is an open-source, Redis-backed traffic-control system that enables multiple application instances to enforce shared traffic limits through distributed coordination.

When an application runs across multiple instances, enforcing a global request limit becomes more complicated. Each instance has its own memory and local counters. Without coordination, independently enforced limits can exceed the intended global capacity.

Distributed Traffic Control addresses this problem by providing a centralized traffic-decision service backed by Redis. Multiple application instances can request traffic decisions against shared policies and coordinated capacity.

The system combines two coordination paths:

1. **Lease-based capacity allocation** — gateways reserve portions of a shared global capacity pool and consume their allocated capacity.
2. **Distributed token bucket** — gateways atomically consume tokens from a shared Redis bucket.

## Why Distributed Traffic Control?

Consider an application running three instances with a global limit of 1,000 requests.

If each instance independently allows 1,000 requests, the combined system could allow up to 3,000 requests instead of the intended global limit.

Distributed Traffic Control coordinates these decisions through shared Redis state, helping participating instances enforce a common capacity boundary.

## Key Capabilities

- **Distributed traffic decisions:** Coordinate traffic evaluation across multiple gateway instances.
- **Redis-backed coordination:** Maintain shared capacity and policy state using Redis.
- **Lease-based allocation:** Reserve portions of global capacity for individual gateway instances.
- **Atomic operations:** Use Redis Lua scripts for critical distributed state transitions.
- **Multiple algorithms:** Support Token Bucket, Fixed Window, and Sliding Window traffic-control algorithms.
- **Policy management:** Create, retrieve, update, activate, and deactivate traffic policies.
- **Observability:** Integrate Micrometer, Prometheus, Grafana, and OpenTelemetry tracing.
- **Containerized environment:** Run multiple gateway instances and supporting infrastructure using Docker Compose.
- **Lease lifecycle management:** Support lease acquisition, consumption, renewal, release, and expiration.
- **Capacity reclamation:** Recover unused capacity from expired leases during subsequent acquisitions.
- **Concurrency safeguards:** Protect local allocator lifecycle operations and distributed state transitions.
- **Testing:** Include JUnit 5 and Testcontainers integration tests.
- **Performance validation:** Include k6-based load testing and documented benchmark results.
- **Deployment:** Provide Docker Compose and AWS deployment guidance.

## Who Is It For?

- **Backend developers** interested in enforcing shared traffic limits across distributed application instances.
- **Spring Boot developers** exploring Redis-backed coordination and traffic-control integration.
- **Students and learners** studying distributed systems, concurrency, atomic operations, and resource allocation.
- **Open-source contributors** interested in backend infrastructure and distributed systems engineering.

---

## 🏗️ Architecture

The system separates local request evaluation from distributed capacity management.

```mermaid
flowchart TB
    R[Incoming Traffic] --> G1[Gateway 1]
    R --> G2[Gateway 2]
    R --> G3[Gateway 3]

    G1 --> E1[Traffic Decision Engine]
    G2 --> E2[Traffic Decision Engine]
    G3 --> E3[Traffic Decision Engine]

    E1 --> L1[Local Quota Enforcement]
    E2 --> L2[Local Quota Enforcement]
    E3 --> L3[Local Quota Enforcement]

    L1 --> C[Capacity Allocation]
    L2 --> C
    L3 --> C

    C --> LC[Redis Lease Coordinator]
    LC --> RDS[(Redis Global Capacity)]

    E1 --> D1[Traffic Decision]
    E2 --> D2[Traffic Decision]
    E3 --> D3[Traffic Decision]
```

### Core concepts

| Component | Responsibility |
|---|---|
| Traffic Subject | Identifies the entity generating traffic |
| Traffic Policy | Defines the traffic-control rules |
| Local Quota | Maintains fast, instance-local quota state |
| Capacity Allocator | Requests additional capacity when needed |
| Redis Lease Coordinator | Coordinates shared capacity across instances |
| Redis | Stores global capacity and distributed lease state |

### Distributed coordination

Redis Lua scripts are used to perform critical distributed state mutations atomically.

Leases provide bounded capacity reservations to individual gateways. Unused capacity can be returned through release and expiration reclamation.

For the complete design, see the [Architecture Documentation](docs/architecture/overview.md).

---

## 🛠️ Technology Stack

| Area | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.1.1 |
| Build Tool | Maven |
| Distributed Coordination | Redis 7 |
| Atomic Operations | Redis Lua |
| Containerization | Docker / Docker Compose |
| Metrics | Micrometer |
| Monitoring | Prometheus |
| Dashboards | Grafana |
| Distributed Tracing | OpenTelemetry / Jaeger |
| Testing | JUnit 5 / Testcontainers |
| Load Testing | k6 |
| Cloud Infrastructure | AWS EC2, ECR, ALB, ElastiCache, SSM |

---

## Quick Start

Get Distributed Traffic Control running locally using Docker Compose.

### Prerequisites

- Java 21
- Docker Desktop or Docker Engine with Docker Compose V2
- Git

### 1. Clone the repository

```bash
git clone https://github.com/yashdotdev13/distributed-traffic-control.git
cd distributed-traffic-control
```

### 2. Verify the project

**Windows PowerShell**

```powershell
.\mvnw.cmd -B verify
```

**Linux / macOS**

```bash
./mvnw -B verify
```

### 3. Build the Docker image

```bash
docker build -t distributed-traffic-control:latest .
```

### 4. Start the services

```bash
docker compose up -d
docker compose ps
```

The environment starts:

- Three Spring Boot gateway instances.
- Redis for shared coordination.
- Prometheus for metrics collection.
- Grafana for dashboards.
- Jaeger for distributed tracing.

### 5. Verify the gateways

```text
http://localhost:8081/actuator/health
http://localhost:8082/actuator/health
http://localhost:8083/actuator/health
```

Each healthy gateway should report its application health status.

### 6. Send your first traffic evaluation request

The following example uses PowerShell:

```powershell
$body = @{
    requestId = "request-001"
    subject = @{
        subjectId = "user-123"
        type = "USER"
    }
    resource = "/api/orders"
    requestedAt = (Get-Date).ToUniversalTime().ToString("o")
} | ConvertTo-Json -Depth 5

Invoke-RestMethod `
    -Uri "http://localhost:8081/api/v1/traffic/evaluate" `
    -Method POST `
    -ContentType "application/json" `
    -Body $body
```

You can send the same request to ports `8082` and `8083` to evaluate traffic through different gateway instances.

**Note:** `ALLOWED` and `REJECTED` are traffic-decision outcomes. A rejected decision can still be returned with HTTP 200 because the evaluation itself completed successfully.

### 7. Explore observability

| Component | URL |
|---|---|
| Gateway 1 | http://localhost:8081 |
| Gateway 2 | http://localhost:8082 |
| Gateway 3 | http://localhost:8083 |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 |
| Jaeger | http://localhost:16686 |

For detailed setup instructions, environment variables, configuration, and API examples, refer to the [Getting Started Guide](docs/getting-started/installation.md).

### 8. Stop the environment

```bash
docker compose down
```
---

## 🌐 API

The primary traffic evaluation endpoint is:

```http
POST /api/v1/traffic/evaluate
Content-Type: application/json
```

The endpoint evaluates an incoming request against the applicable traffic policy and returns a traffic-control decision.

Possible decision statuses:

```text
ALLOWED
REJECTED
```

A `REJECTED` traffic decision does not necessarily mean the HTTP request itself failed. The application can return a valid HTTP response containing a rejection decision.

For request and response examples, policy endpoints, and API details, see the [API Reference](docs/reference/api.md).

---

## 📊 Observability

The application provides operational visibility through metrics and distributed tracing.

| Component | Purpose |
|---|---|
| Micrometer | Application metrics and observations |
| Prometheus | Metrics collection |
| Grafana | Metrics dashboards |
| OpenTelemetry | Distributed trace instrumentation |
| Jaeger | Local trace visualization |

Prometheus metrics are exposed through:

```text
/actuator/prometheus
```

The instrumentation covers traffic decisions, quota evaluation, and Redis-backed lease operations.

Explore the detailed setup and monitoring instructions:

- [Monitoring Guide](docs/guides/monitoring.md)
- [Redis Operations](docs/operations/redis-operations.md)

---

## ☁️ Deployment

The project includes a multi-instance AWS deployment using:

- Amazon ECR for container image storage.
- Amazon EC2 for gateway instances.
- Application Load Balancer for traffic distribution.
- Amazon ElastiCache for Redis.
- AWS Systems Manager for instance administration.

The deployment has been exercised with gateway failure and recovery scenarios.

> The current AWS environment is a validated reference deployment, not a claim that every production-hardening control is enabled.

For deployment architecture, setup procedures, validation, and cleanup instructions, see the [AWS Deployment Guide](docs/guides/deployment.md).

---

## 🧪 Testing & Validation

The project uses multiple validation approaches:

- Unit and application-level tests.
- Redis integration tests using Testcontainers.
- Concurrent lease allocation tests.
- Multi-gateway runtime validation.
- k6 performance benchmarks.
- Controlled gateway failure and recovery tests.

Detailed test coverage, benchmark methodology, measured results, and validation limitations are documented separately.

**Read:** [Benchmark & Validation](docs/benchmarks/benchmark-and-validation.md)

---

## 📚 Documentation

The documentation is organized by topic so that architecture, implementation, deployment, and operational details remain easy to discover.

### Getting Started

| Document | Description |
|---|---|
| [Installation](docs/getting-started/installation.md) | Prerequisites, local setup, and service startup |
| [Quick Start](docs/getting-started/quick-start.md) | Run the application and make your first traffic evaluation |
| [Configuration](docs/getting-started/configuration.md) | Application configuration and environment variables |

### Architecture

| Document | Description |
|---|---|
| [Architecture Overview](docs/architecture/overview.md) | High-level architecture and system design |
| [Components](docs/architecture/components.md) | Responsibilities and interactions of core components |
| [Distributed Coordination](docs/architecture/distributed-coordination.md) | Redis-backed global coordination and atomic operations |
| [Lease Lifecycle](docs/architecture/lease-lifecycle.md) | Lease acquisition, consumption, renewal, release, and expiration |
| [Failure Handling](docs/architecture/failure-handling.md) | Failure scenarios and recovery behavior |

### Guides

| Document | Description |
|---|---|
| [Local Development](docs/guides/local-development.md) | Local development workflow |
| [Deployment](docs/guides/deployment.md) | AWS deployment architecture and procedure |
| [Monitoring](docs/guides/monitoring.md) | Metrics, tracing, Prometheus, Grafana, and Jaeger |
| [Troubleshooting](docs/guides/troubleshooting.md) | Common issues and troubleshooting steps |

### Operations

| Document | Description |
|---|---|
| [Redis Operations](docs/operations/redis-operations.md) | Redis state, coordination, and operational considerations |
| [Graceful Shutdown](docs/operations/graceful-shutdown.md) | Shutdown behavior and lease cleanup |
| [Production Checklist](docs/operations/production-checklist.md) | Production deployment and hardening checklist |

### Benchmarks

| Document | Description |
|---|---|
| [Benchmark & Validation](docs/benchmarks/benchmark-and-validation.md) | Test results, k6 benchmarks, and distributed validation |

### Reference

| Document | Description |
|---|---|
| [API Reference](docs/reference/api.md) | HTTP endpoints and API contracts |
| [Configuration Reference](docs/reference/configuration-reference.md) | Configuration properties and their defaults |

### Project Design

The original project planning and design documents are also maintained in the repository:

- [Phase 1 — Product Requirements](docs/phase-1-product-requirements/)
- [Phase 2 — System Design](docs/phase-2-system-design/)

For the full documentation website, visit the project's **GitHub Pages documentation site** once deployment is configured.

---

## 🧭 Design Principles

- **Separate local and global state:** Keep the normal request path fast while coordinating shared capacity centrally.
- **Atomic distributed mutations:** Protect shared Redis state from race conditions.
- **Bounded capacity allocation:** Prevent a single gateway from reserving the entire global pool.
- **Explicit lease ownership:** Track which gateway owns allocated capacity.
- **Reclaim unused capacity:** Return released and expired reservations to the shared pool.
- **Operational visibility:** Expose useful metrics and traces without high-cardinality identifiers.
- **Validate distributed behavior:** Test concurrency, failure, recovery, and performance instead of relying on compilation alone.

---

## 🗺️ Roadmap

### Implemented

- [x] Traffic subject and policy modeling
- [x] Token Bucket algorithm
- [x] Fixed Window algorithm
- [x] Sliding Window algorithm
- [x] Local quota enforcement
- [x] Redis-backed global capacity coordination
- [x] Atomic Redis Lua operations
- [x] Lease acquisition, consumption, and renewal
- [x] Lease release and expiration
- [x] Expired-capacity reclamation
- [x] Concurrent allocation protection
- [x] REST traffic evaluation endpoint
- [x] Docker Compose environment
- [x] Prometheus metrics and Grafana monitoring
- [x] OpenTelemetry instrumentation
- [x] Automated CI
- [x] k6 performance validation
- [x] AWS multi-node deployment
- [x] Gateway failure and recovery validation

### Future enhancements

- [ ] HTTPS/TLS and stronger ingress security
- [ ] Authentication and authorization for management APIs
- [ ] Centralized secrets management
- [ ] Highly available Redis with automatic failover
- [ ] CloudWatch alarms and centralized alerting
- [ ] Infrastructure as Code
- [ ] Adaptive capacity allocation
- [ ] Expanded policy-management APIs
- [ ] Persistent policy/configuration storage
- [ ] Kubernetes deployment
- [ ] Autoscaling and adaptive capacity management

---

## 🤝 Contributing

Contributions, suggestions, and issue reports are welcome.

If you would like to contribute:

1. Read the [Contributing Guide](docs/contributing.md).
2. Check existing [issues](https://github.com/yashdotdev13/distributed-traffic-control/issues).
3. Discuss substantial changes before starting implementation.
4. Submit a pull request with a clear description and relevant tests.

---

## 👤 Author

**Yash Chauhan**

[![GitHub](https://img.shields.io/badge/GitHub-yashdotdev13-181717?style=flat-square&logo=github&logoColor=white)](https://github.com/yashdotdev13)

---

## Project Scope and Limitations

Distributed Traffic Control is currently a traffic-decision service, not a reverse proxy or transparent API gateway. Applications must call its evaluation API and enforce the returned decision themselves.

Current limitations:

- Redis is required for distributed coordination.
- The local Docker Compose environment uses a single Redis instance.
- Redis high availability and automatic failover have not been validated.
- Expired leases are reclaimed during subsequent allocation attempts; there is no background reclamation worker.
- Automatic lease renewal scheduling is not implemented.
- Multi-gateway throughput does not currently demonstrate linear scaling.

See the [Failure Handling](docs/architecture/failure-handling.md) and [Benchmark and Validation](docs/benchmarks/benchmark-and-validation.md) documentation for details.

## Roadmap

| Version | Focus |
|---|---|
| v1.0.0 | Initial release |
| v1.1.0 | Core correctness, concurrency, and performance hardening |
| v1.2.0 | Algorithm hardening, extensibility, distributed concurrency, and validation |
| v1.3.0 | Advanced hierarchical policies |
| v1.4.0 | Resilience and distributed failure handling |
| v1.5.0 | Dynamic policy management |
| v1.6.0 | Spring Boot integration and developer experience |
| v1.7.0 | Advanced observability |
| v2.0.0 | Mature platform architecture and production scalability |

See the [full documentation](https://yashdotdev13.github.io/distributed-traffic-control/) for architecture, setup, operations, and contribution guidance.
## License

Distributed Traffic Control is licensed under the [Apache License 2.0](LICENSE).
