# Contributing

Thank you for your interest in contributing to Distributed Traffic Control!

Contributions of all kinds are welcome, including bug fixes, performance improvements, documentation updates, tests, and architectural enhancements.

This document explains how to prepare your development environment, work with the codebase, validate changes, and submit contributions.

## 1. Before you begin

Before contributing, make sure you have:

- Git
- Java Development Kit (JDK) 21
- Docker
- Docker (for Testcontainers-based integration tests and Redis-backed examples)
- A GitHub account

Familiarity with Java, Spring Boot, Redis, and distributed systems is helpful.

## 2. Fork and clone the repository

Start by creating a fork of the repository on GitHub.

Clone your fork:

```bash
git clone https://github.com/<your-github-username>/distributed-traffic-control.git
cd distributed-traffic-control
```

Add the original repository as the upstream remote:

```bash
git remote add upstream https://github.com/yashdotdev13/distributed-traffic-control.git
```

Verify your remotes:

```bash
git remote -v
```

## 3. Prepare the development environment

Copy the example environment file:

**PowerShell:**

```powershell
Copy-Item .env.example .env
```

**Linux/macOS:**

```bash
cp .env.example .env
```

Review the environment variables in `.env` and configure the values required for your local setup.

Verify Java and Docker:

```bash
java -version
docker --version
docker compose version
```

The project uses Java 21.

## 4. Create a feature branch

Create a separate branch for each contribution.

```bash
git checkout -b feat/your-feature-name
```

For bug fixes:

```bash
git checkout -b fix/short-description
```

For documentation changes:

```bash
git checkout -b docs/short-description
```

Use a descriptive branch name that communicates the purpose of the change.

## 5. Understand the project structure

The v2.0.0 codebase is organized as a Maven multi-module library. Start with these modules:

| Module | Responsibility |
|---|---|
| `distributed-traffic-control-core` | Framework-independent API and domain abstractions |
| `distributed-traffic-control-redis` | Redis-backed implementations |
| `distributed-traffic-control-spring-boot-autoconfigure` | Base Spring Boot auto-configuration |
| `distributed-traffic-control-spring-boot-autoconfigure-redis` | Redis-specific auto-configuration |
| `distributed-traffic-control-spring-boot-starter` | Base consumer starter |
| `distributed-traffic-control-spring-boot-starter-redis` | Redis-backed consumer starter |
| `distributed-traffic-control-spring-boot-starter-web` | Optional MVC integration |

The `distributed-traffic-control-legacy` module retains the earlier application implementation. New library work should target the appropriate v2 module rather than extending the legacy application by default.

For a deeper understanding, read the [Architecture Overview](architecture/overview.md) before changing core coordination behavior.

## 6. Build and test your changes

Use the Maven wrapper to build the project.

**PowerShell:**

```powershell
.\mvnw.cmd clean verify
```

**Linux/macOS:**

```bash
./mvnw clean verify
```

Run tests without cleaning:

```powershell
.\mvnw.cmd test
```

Build the application package:

```powershell
.\mvnw.cmd package
```

If your changes affect Redis integration, distributed leases, or container behavior, run the relevant integration tests as well.

Some integration tests require Docker because they use Testcontainers.

Before submitting your changes, make sure that:

- The project compiles successfully.
- Relevant tests pass.
- Existing tests have not regressed.
- New behavior is covered by appropriate tests.
- Docker-dependent tests can run in an environment with Docker available.

## 7. Coding guidelines

Keep contributions consistent with the existing codebase.

### General guidelines

- Follow existing Java naming and formatting conventions.
- Prefer clear, maintainable implementations over unnecessary abstractions.
- Keep classes focused on a single responsibility.
- Avoid unrelated changes in a pull request.
- Handle exceptions explicitly and preserve useful error information.
- Validate external input where appropriate.

### Distributed coordination changes

Changes to distributed coordination require particular care.

- Preserve atomicity for shared Redis operations.
- Use Lua scripts when an operation requires multiple Redis commands to execute atomically.
- Consider concurrent access from multiple consumer application instances.
- Handle missing, expired, and exhausted leases explicitly.
- Avoid assuming that local in-memory state is shared across gateway instances.
- Consider Redis unavailability and recovery behavior.
- Add tests for failure and concurrency scenarios where appropriate.

### Configuration changes

When adding or changing configuration:

- Provide sensible defaults where appropriate.
- Validate configuration values.
- Document environment variables and configuration properties.
- Consider the impact on existing deployments.

## 8. Documentation contributions

Documentation is an important part of the project.

When changing application behavior, update the relevant documentation where necessary.

Documentation is maintained using MkDocs Material.

To preview the documentation locally:

```powershell
python -m mkdocs serve
```

To build the documentation:

```powershell
python -m mkdocs build --strict
```

The strict build helps identify navigation and documentation issues before changes are submitted.

## 9. Commit your changes

Review your changes before committing:

```bash
git status
git diff
git diff --check
```

Use a clear commit message.

Examples:

```bash
git commit -m "feat: add lease renewal support"
git commit -m "fix: handle expired lease consumption"
git commit -m "test: add Redis lease integration tests"
git commit -m "docs: improve distributed coordination guide"
```

Keep commits focused on a single logical change.

## 10. Push and open a pull request

Push your feature branch:

```bash
git push -u origin feat/your-feature-name
```

Open a pull request against the repository's default branch on GitHub.

A useful pull request description should include:

### Summary

Explain what changed and why.

### Implementation

Describe the important technical decisions and affected components.

### Testing

List the commands and tests executed, including whether Docker-dependent tests were run.

### Related issues

Link any related GitHub issues.

For example:

```text
Closes #123
```

Only use an issue reference when your contribution actually addresses that issue.

## 11. Pull request checklist

Before submitting your pull request, verify:

- [ ] The change has a clear purpose.
- [ ] The implementation follows existing conventions.
- [ ] Relevant tests have been added or updated.
- [ ] Tests pass locally.
- [ ] Docker-dependent tests have been considered.
- [ ] No unrelated files or changes are included.
- [ ] `git diff --check` passes.
- [ ] Documentation has been updated where necessary.
- [ ] Commit messages are descriptive.
- [ ] The pull request description explains the implementation and validation.

## 12. Reporting bugs and suggesting improvements

If you discover a bug or have an improvement idea, open an issue in the GitHub repository.

Include as much relevant information as possible:

- A clear description of the problem.
- Steps to reproduce the behavior.
- Expected behavior.
- Actual behavior.
- Relevant logs or error messages.
- Environment details, including Java, Docker, and Redis versions where relevant.

For distributed coordination issues, include relevant consumer-application and Redis logs while avoiding secrets and sensitive data.

## 13. Questions and discussions

For questions about architecture, implementation, or potential enhancements, use the repository's GitHub Issues and discussions where available.

Please keep technical discussions focused and include enough context for others to understand the problem.

Thank you for helping improve Distributed Traffic Control!