# Build context is the project root (the parent pom is needed), so use docker-compose from webapp/ or:
#   docker build -f webapp/Dockerfile -t simpleapp-webapp .

# ---- build stage ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
# -Dspring.profiles.active=POSTGRESQL activates the jdbc-postgresql Maven profile, which bundles the PostgreSQL driver
RUN mvn -B -pl webapp -am -DskipTests -Dspring.profiles.active=POSTGRESQL clean package

# ---- runtime stage ----
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/webapp/target/*-exec.jar /app/app.jar
ENV JAVA_OPTS="-Xmx512m"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
