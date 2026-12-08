

# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
RUN chmod +x mvnw

COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    for i in 1 2 3 4 5; do \
      ./mvnw package -DskipTests -B && exit 0; \
      echo "Attempt $i failed, retrying..."; sleep 10; \
    done; exit 1

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
