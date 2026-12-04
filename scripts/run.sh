#!/usr/bin/env bash
# Starts the MiniExchange server with the settings from .env.
set -euo pipefail

cd "$(dirname "$0")/.."               # go to the project folder (the parent of scripts/), wherever this is called from

ENV_FILE=".env"
JAR="target/miniexchange.jar"

if [[ ! -f "$ENV_FILE" ]]; then
    echo "Missing $ENV_FILE: copy .env.example to .env and fill in your values." >&2
    exit 1
fi
if [[ ! -f "$JAR" ]]; then
    echo "Missing $JAR: run 'make build' first (or simply 'make server')." >&2
    exit 1
fi

set -a                                # export every variable that .env defines
# shellcheck source=/dev/null
source "$ENV_FILE"
set +a

exec java -jar "$JAR"                 # java replaces this script: Ctrl+C goes straight to the server
