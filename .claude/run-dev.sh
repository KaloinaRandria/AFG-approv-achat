#!/bin/sh
# Lancement en profil dev sous macOS (équivalent de run-dev.cmd pour Windows).
# Profils dev + local : base PostgreSQL locale ACHAT_APPROV_LOCAL (voir restaurer-base-locale.sh).
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
cd "$(dirname "$0")/.." || exit 1
exec ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,local -Dspring-boot.run.arguments="--server.port=8081"
