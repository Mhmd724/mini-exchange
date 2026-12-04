#!/usr/bin/env bash
# Checks that the tools MiniExchange needs are installed: ./doctor.sh
set -uo pipefail                      # no -e: keep checking after a missing tool

problems=0

ok()      { echo "  ok        $1"; }
missing() { echo "  MISSING   $1: $2"; problems=1; }

require() {                           # require <command> <what it is for> <how to install>
    if command -v "$1" > /dev/null; then
        ok "$1"
    else
        missing "$1" "needed to $2 (install: $3)"
    fi
}

echo "Required:"
require java       "run the server"                 "sudo apt install openjdk-21-jdk"
require mvn        "build and test"                 "sudo apt install maven"
require shellcheck "check the scripts"              "sudo apt install shellcheck"
require nc         "connect as a trader"            "sudo apt install netcat-openbsd"
require docker     "run the database tests"         "https://docs.docker.com/engine/install/"

if command -v java > /dev/null; then
    version=$(java -version 2>&1 | awk -F'"' '/version/ {print $2}' | cut -d. -f1)
    if [[ "$version" =~ ^[0-9]+$ ]] && (( version >= 21 )); then
        ok "java version $version"
    else
        missing "java version ${version:-unknown}" "Java 21 or newer is needed"
    fi
fi

if command -v docker > /dev/null && ! docker info > /dev/null 2>&1; then
    missing "docker daemon" "Docker is installed but not running (start Docker first)"
fi

echo "Optional:"
if command -v rlwrap > /dev/null; then
    ok "rlwrap"
else
    echo "  optional  rlwrap: arrow keys and history in 'make client' (install: sudo apt install rlwrap)"
fi

if (( problems )); then
    echo "Some required tools are missing: install them, then run 'make doctor' again."
fi
exit "$problems"
