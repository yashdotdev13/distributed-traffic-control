# ---------- Build stage ----------
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

# Build the legacy Spring Boot application from the multi-module Maven project.
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY distributed-traffic-control-core/pom.xml distributed-traffic-control-core/pom.xml
COPY distributed-traffic-control-redis/pom.xml distributed-traffic-control-redis/pom.xml
COPY distributed-traffic-control-spring-boot-autoconfigure/pom.xml distributed-traffic-control-spring-boot-autoconfigure/pom.xml
COPY distributed-traffic-control-spring-boot-autoconfigure-redis/pom.xml distributed-traffic-control-spring-boot-autoconfigure-redis/pom.xml
COPY distributed-traffic-control-spring-boot-starter/pom.xml distributed-traffic-control-spring-boot-starter/pom.xml
COPY distributed-traffic-control-spring-boot-starter-redis/pom.xml distributed-traffic-control-spring-boot-starter-redis/pom.xml
COPY distributed-traffic-control-spring-boot-starter-web/pom.xml distributed-traffic-control-spring-boot-starter-web/pom.xml
COPY distributed-traffic-control-legacy/pom.xml distributed-traffic-control-legacy/pom.xml

RUN chmod +x mvnw && ./mvnw -B -pl distributed-traffic-control-legacy -am dependency:go-offline

COPY distributed-traffic-control-core/src distributed-traffic-control-core/src
COPY distributed-traffic-control-redis/src distributed-traffic-control-redis/src
COPY distributed-traffic-control-spring-boot-autoconfigure/src distributed-traffic-control-spring-boot-autoconfigure/src
COPY distributed-traffic-control-spring-boot-autoconfigure-redis/src distributed-traffic-control-spring-boot-autoconfigure-redis/src
COPY distributed-traffic-control-legacy/src distributed-traffic-control-legacy/src

RUN ./mvnw -B -pl distributed-traffic-control-legacy -am -DskipTests package

# ---------- Runtime stage ----------
FROM eclipse-temurin:21-jre AS runtime

WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 appuser \
    && useradd --system --uid 10001 --gid appuser \
        --no-create-home appuser

COPY --from=build --chown=10001:10001 /app/distributed-traffic-control-legacy/target/*-exec.jar /app/app.jar
COPY --chown=10001:10001 config/application.properties /app/config/application.properties

USER 10001:10001

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
