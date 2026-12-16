# Build context is the project root (the parent pom is needed), so use docker-compose from webapp/ or:
#   docker build -f webapp/Dockerfile -t simpleapp-webapp .

# indeftly-appspace source is supplied as the named build context "indeftly" (see docker-compose.yml
# additional_contexts). Plain `docker build` needs: --build-context indeftly=../../indeftly/indeftly-appspace

# ---- build stage ----
FROM maven:3.9-eclipse-temurin-17 AS build

# 1) Install the indeftly-appspace 1.0.0-SNAPSHOT modules into the container's local repo
#    (the webapp depends on them; they are not published to a remote repository).
WORKDIR /indeftly
COPY --from=indeftly . .
RUN mvn -B -DskipTests clean install

# 2) Build the causeway app
WORKDIR /workspace
COPY . .
# -Dspring.profiles.active=POSTGRESQL activates the jdbc-postgresql Maven profile, which bundles the PostgreSQL driver
RUN mvn -B -pl webapp -am -DskipTests -Dspring.profiles.active=POSTGRESQL clean package

# ---- runtime stage ----
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/webapp/target/*-exec.jar /app/app.jar
ENV JAVA_OPTS="-Xmx512m"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
