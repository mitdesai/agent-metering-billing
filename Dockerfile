# Build stage: compile and package with the Maven wrapper, as a reviewer with JDK 21 would.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -q dependency:go-offline
COPY src src
RUN ./mvnw -q -DskipTests package && cp target/metering-*.jar /app.jar

# Run stage: just a Java 21 runtime and the jar.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app.jar /app/app.jar
# The ledger file lives in /app/data; mount a volume there to keep it between runs.
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
