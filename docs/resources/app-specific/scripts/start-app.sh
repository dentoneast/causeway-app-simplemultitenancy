#!/usr/bin/env bash
# usage: start-app.sh PORT LOG [extra java args...]   (test fixture; not part of the repository)
set -a; source /tmp/b4/app.env; set +a
PORT=$1; LOG=$2; shift 2
JAR=/home/dentoneast/Development/projects/causeway-app-simplemultitenancy/webapp/target/simplemultitenancy-webapp-3.6.0-exec.jar
cd /tmp/b4 && exec java -jar "$JAR" --spring.profiles.active=POSTGRESQL,ADMIN_UI --server.port="$PORT" \
  --causeway.auth.bearer.jwk-set-uri=http://127.0.0.1:8097/jwks.json \
  --causeway.auth.bearer.issuer=https://idp.local.test/ \
  --causeway.auth.bearer.audience=simplemultitenancy-api \
  --spring.datasource.url='jdbc:postgresql://127.0.0.1:36433/simplemultitenancy?stringtype=unspecified' \
  --eclipselink.appspace.default-id=00000000-0000-0000-0000-000000000001 "$@" > "$LOG" 2>&1
