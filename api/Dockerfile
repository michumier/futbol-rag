FROM maven:3.9-eclipse-temurin-25 AS base
WORKDIR /api
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src

FROM base AS test
CMD ["mvn", "-B", "test"]

FROM base AS build
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:25-jre
WORKDIR /api
COPY --from=build /api/target/*.jar api.jar
USER 1000
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "api.jar"]
