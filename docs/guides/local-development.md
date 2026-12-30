# Local Development Guide

This guide covers building, testing, and running the v2.0.0 library and its Spring Boot consumer example.

Version 2.0.0 is a library integration model. The older multi-gateway Docker Compose workflow is not the standard way to develop or consume the v2 library.

## 1. Prerequisites

Install:

- JDK 21
- Git
- Docker Desktop (required for Redis and Testcontainers-based integration tests)
- Maven wrapper included in the repository

Verify Java:

```powershell
java -version
```

## 2. Build the project

From the repository root, run:

```powershell
.\mvnw.cmd clean install
```

This builds the Maven reactor and installs the project artifacts into the local Maven repository so the example consumer can resolve them.

To run verification without installing:

```powershell
.\mvnw.cmd clean verify
```

## 3. Run tests

Run the complete test suite:

```powershell
.\mvnw.cmd test
```

Some Redis integration tests use Testcontainers and therefore require Docker to be available.

When investigating a module, run its tests through the Maven reactor with the required dependencies:

```powershell
.\mvnw.cmd -pl distributed-traffic-control-core -am test
```

Replace the module name with the module being investigated.

## 4. Run the consumer example

The in-process integration example is located at:

`examples/spring-boot-autoconfiguration-consumer`

Build and install the library modules first. Then start Redis if using the Redis starter:

```powershell
docker run --name traffic-control-redis -p 6379:6379 -d redis:7
```

Run the consumer example from its directory:

```powershell
.\mvnw.cmd spring-boot:run
```

If the example is configured to use Redis, ensure its Spring Boot Redis connection points to the Redis instance you started. See the example README for its current port, request format, and endpoint details.

## 5. Local versus Redis-backed development

Use the base starter to exercise local in-memory implementations. This is useful for single-process development and tests.

Use the Redis starter when testing shared policy storage or distributed lease coordination across application instances. Configure a unique `allocation.node-id` for each participating instance and point all instances at the same Redis service.

Do not assume local in-memory state is shared between application processes.

## 6. Useful development checks

Before opening a pull request:

1. Run the relevant module tests.
2. Run `.\mvnw.cmd clean verify` from the repository root.
3. Check formatting and static-analysis failures reported by the build.
4. Verify that documentation and example configuration match the actual v2 starter behavior.

## 7. Related documentation

- [Installation](../getting-started/installation.md)
- [Quick Start](../getting-started/quick-start.md)
- [Configuration](../getting-started/configuration.md)
- [Architecture Overview](../architecture/overview.md)
- [Monitoring](monitoring.md)
- [Troubleshooting](troubleshooting.md)
- [Contributing](../contributing.md)
