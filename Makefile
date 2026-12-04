# MiniExchange task menu: run `make` to see the tasks.
.DEFAULT_GOAL := help

JAR        := target/miniexchange.jar
SOURCES    := pom.xml $(shell find src/main -type f)
SCRIPTS    := $(wildcard scripts/*.sh)
LINT_STAMP := target/.lint-ok

.PHONY: help setup doctor lint build test check server client clean re

help:
	@echo "make setup   first time only: create .env from .env.example"
	@echo "make doctor  check that the needed tools are installed"
	@echo "make build   build the runnable jar (only when the code changed)"
	@echo "make test    run all the tests"
	@echo "make lint    check the shell scripts with ShellCheck (only when they changed)"
	@echo "make check   lint + all tests + jar: exactly what CI runs"
	@echo "make server  lint + build, then start the server (needs .env)"
	@echo "make client  lint, then connect as a trader"
	@echo "make clean   delete the build output"
	@echo "make re      clean, then build from scratch"

setup: .env

.env:
	cp .env.example .env
	@chmod 600 .env
	@echo "Created .env: now edit it and set your own DB_PASSWORD."

doctor:
	@scripts/doctor.sh

lint: $(LINT_STAMP)

$(LINT_STAMP): $(SCRIPTS)
	shellcheck $(SCRIPTS)
	@mkdir -p $(@D)
	@touch $@

build: $(JAR)

$(JAR): $(SOURCES)
	mvn -q package -DskipTests

test:
	mvn test

check: lint
	mvn -B verify

server: lint build
	@scripts/run.sh

client: lint
	@scripts/client.sh

clean:
	mvn -q clean

re: clean build
