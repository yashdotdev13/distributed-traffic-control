# Installation

This guide explains how to add Distributed Traffic Control v2 to an existing Spring Boot application.

> **Artifact availability:** The v2.0.0 coordinates are defined in the project, but public Maven repository availability has not been confirmed. Build and install the project locally first, or use a Maven repository where these artifacts have been published.

## Prerequisites

- JDK 21.
- A Spring Boot application. The v2 example consumer currently uses Spring Boot 4.1.1; compatibility with other Spring Boot versions has not been established here.
- Maven, or the Maven Wrapper included in this repository.
- Redis only if you choose the Redis-backed starter.

## Choose a starter

| Artifact | Use it when |
|---|---|
| `distributed-traffic-control-spring-boot-starter` | You want the default in-memory implementation for a single application instance or local development. |
| `distributed-traffic-control-spring-boot-starter-redis` | You need Redis-backed policy storage and lease coordination shared across application instances. |
| `distributed-traffic-control-spring-boot-starter-web` | Your application uses Spring MVC and you want the optional MVC integration dependency. This builds on the base starter. |

Choose the Redis starter when multiple application instances need to coordinate through the same Redis deployment. The base starter does not require Redis.

## Build and install the artifacts locally

Clone the repository if you have not already:

```powershell
git clone https://github.com/yashdotdev13/distributed-traffic-control.git
cd distributed-traffic-control
```

Build and install the Maven reactor into your local Maven repository:

**Windows PowerShell**

```powershell
.\mvnw.cmd clean install
```

**Linux or macOS**

```bash
./mvnw clean install
```

Wait for the build to complete successfully. Your consuming project can then resolve the v2.0.0 artifacts from the local Maven repository.

## Add the dependency to your application

Add the dependency for the starter you selected to your application's `pom.xml`.

**Base starter (in-memory)**

```xml
<dependency>
    <groupId>io.github.yashdotdev13</groupId>
    <artifactId>distributed-traffic-control-spring-boot-starter</artifactId>
    <version>2.0.0</version>
</dependency>
```

**Redis starter**

```xml
<dependency>
    <groupId>io.github.yashdotdev13</groupId>
    <artifactId>distributed-traffic-control-spring-boot-starter-redis</artifactId>
    <version>2.0.0</version>
</dependency>
```

**Spring MVC starter**

```xml
<dependency>
    <groupId>io.github.yashdotdev13</groupId>
    <artifactId>distributed-traffic-control-spring-boot-starter-web</artifactId>
    <version>2.0.0</version>
</dependency>
```

Do not add all three by default. Select the starter that matches the integration you need. The Redis starter already brings in the base starter.

## Configure Redis when using the Redis starter

Provide the connection details for your Redis instance using Spring Boot's standard Redis properties. For example:

```properties
spring.data.redis.host=localhost
spring.data.redis.port=6379
```

The Redis-backed integration also supports project-specific settings, such as the key namespace and failure strategy. See the [Configuration Guide](configuration.md) for the available settings and details.

Make sure Redis is reachable from the application. If the application itself runs in a container, use the Redis service hostname on the container network rather than `localhost`.

## Verify the integration

Start your Spring Boot application and confirm that it starts without dependency or auto-configuration errors. The starter provides the library's auto-configuration; your application can inject the `TrafficControlService` and manage policies through `PolicyStore`.

Continue with the [Quick Start](quick-start.md) to register a policy and evaluate a traffic-control request.

## Troubleshooting

**Maven cannot resolve the v2.0.0 dependency**

Confirm that `clean install` completed successfully in the library repository and that the consuming application's dependency coordinates match the selected starter. If you are using a remote repository, verify that v2.0.0 has actually been published there and that the repository is configured in your Maven settings or project.

**Redis connection fails**

Check that Redis is running and that the host and port are reachable from the Spring Boot application. For containerized applications, use the service name on the shared container network.

**Application starts with an unexpected implementation**

Check which starter is on the classpath and review your application-defined beans. The auto-configuration is designed to back off when matching application beans are already provided.

## Next steps

- [Quick Start](quick-start.md) — register a policy and evaluate a request.
- [Configuration](configuration.md) — review the supported configuration properties.
- [Architecture Overview](../architecture/overview.md) — understand the library modules and integration design.
