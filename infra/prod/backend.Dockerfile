FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml .
COPY backend/src/main src/main
# Preserve Flyway's version sequence with production-only bootstrap data.
COPY infra/prod/seed/V2__production_site.sql /tmp/V2__production_site.sql
RUN --mount=type=cache,target=/root/.m2 test -f src/main/resources/db/migration/V2__examples.sql \
    && rm src/main/resources/db/migration/V2__examples.sql \
    && mv /tmp/V2__production_site.sql src/main/resources/db/migration/ \
    && mvn -B -ntp -DskipTests package \
    && cp target/shop-*.jar /tmp/shop.jar

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /tmp/shop.jar shop.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/shop.jar"]
