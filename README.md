# mulesoft-example

[![Mule Runtime](https://img.shields.io/badge/Mule%20Runtime-4.9.0-00A0DF?logo=mulesoft&logoColor=white)](https://docs.mulesoft.com/)
[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](https://bell-sw.com/)
[![Maven](https://img.shields.io/badge/Maven-3.9.16-C71A36?logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![Docker Compose](https://img.shields.io/badge/Docker%20Compose-Mule%20Kernel-2496ED?logo=docker&logoColor=white)](compose.yaml)
[![Testcontainers](https://img.shields.io/badge/Testcontainers-1.21.4-2496ED?logo=docker&logoColor=white)](src/test/java/dev/dashaun/e2e/HelloApiIT.java)

A standalone Mule 4 HTTP "Hello World" application packaged as a `mule-application`, complete with a Maven Wrapper, local Docker Compose runtime using open-source Mule Kernel 4.9.0, and runtime-agnostic Testcontainers end-to-end contract tests.

```mermaid
flowchart LR
    Client["HTTP Client"] -->|"GET /hello :8081"| Listener["http:listener (GET)"]
    Listener --> Logger["logger (INFO)"]
    Logger --> Payload["set-payload (application/json)"]
    Payload -->|"200 OK JSON"| Client
```

## Prerequisites

- **Java 17** (pinned via [`.sdkmanrc`](.sdkmanrc); run `sdk env` if using [SDKMAN](https://sdkman.io/))
- **Docker** (for running locally with Docker Compose and for Testcontainers E2E tests)
- Maven is included via the Maven Wrapper (`./mvnw`), so no separate Maven installation is required.

## Quickstart

### 1. Build the Mule application archive

```bash
./mvnw clean package
```

This produces `target/mulesoft-example-1.0.0-SNAPSHOT-mule-application.jar`.

### 2. Run locally with Docker Compose

```bash
docker compose up
```

[`compose.yaml`](compose.yaml) builds and caches a multi-architecture (`arm64` and `amd64`) `mule-kernel:4.9.0` image from the official MuleSoft Kernel 4.9.0 distribution, copies the packaged `.jar` from `target/` into `/opt/mule/apps/`, and exposes port `8081`.

### 3. Test the endpoint

```bash
curl -i http://localhost:8081/hello
```

Expected response:

```http
HTTP/1.1 200
Content-Type: application/json

{"message": "Hello from MuleSoft!"}
```

Stop the container with `Ctrl+C` or `docker compose down`.

## API Contract

| Method | Path | Status | Content-Type | Response |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/hello` | `200 OK` | `application/json` | `{"message": "Hello from MuleSoft!"}` |
| `POST` | `/hello` | `405 Method Not Allowed` | | Rejected by `allowedMethods="GET"` |

Requests to `GET /hello` emit an `INFO` log entry with the message `Received request for /hello`.

## End-to-End Tests

[`HelloApiIT.java`](src/test/java/dev/dashaun/e2e/HelloApiIT.java) validates the HTTP contract using only `java.net.http.HttpClient`, JUnit Jupiter, and Testcontainers, with no MuleSoft or web framework test dependencies.

### Run the full containerized E2E suite

```bash
./mvnw clean verify -Pe2e
```

When no external URL is supplied, Testcontainers inspects `target/` and starts the appropriate container automatically:

| Artifact in `target/` | Container Runtime |
| :--- | :--- |
| `*-mule-application.jar` | Mule Kernel 4.9.0 (`mule-kernel:4.9.0`) |
| Standalone executable `.jar` | `eclipse-temurin:17-jdk` running `java -jar` |

### Run against an already-running instance

To target an existing local or remote deployment (such as `docker compose up` or a cloud route) without starting a Testcontainers container, pass `-Dapp.baseUrl` or set `APP_BASE_URL`:

```bash
./mvnw test -Dtest=HelloApiIT -Dapp.baseUrl=http://localhost:8081
```

### Verified assertions

| Test | Assertion |
| :--- | :--- |
| `getHelloReturns200WithJsonContentType` | `GET /hello` returns HTTP `200` with `Content-Type: application/json` |
| `getHelloReturnsExpectedGreetingPayload` | `GET /hello` returns a valid JSON object with `message` equal to `"Hello from MuleSoft!"` |
| `postHelloIsRejectedWithMethodNotAllowed` | `POST /hello` returns HTTP `405` |

## Project Structure

```text
mulesoft-example/
├── .mvn/wrapper/                  # Maven Wrapper configuration (Maven 3.9.16)
├── .sdkmanrc                      # JDK 17 version pin for SDKMAN
├── compose.yaml                   # Local Mule Kernel 4.9.0 Docker Compose setup
├── mule-artifact.json             # Mule 4.9.0 runtime descriptor (Java 17)
├── mvnw / mvnw.cmd                # Maven Wrapper scripts
├── pom.xml                        # Mule 4 Maven build and E2E test profile
└── src/
    ├── main/mule/
    │   └── hello-api.xml          # HTTP listener config and hello-flow definition
    └── test/java/dev/dashaun/e2e/
        └── HelloApiIT.java        # Runtime-agnostic Testcontainers E2E contract tests
```

## Build Configuration

| Property / Dependency | Value |
| :--- | :--- |
| Maven Coordinates | `dev.dashaun:mulesoft-example:1.0.0-SNAPSHOT` |
| Packaging | `mule-application` |
| Mule Runtime (`app.runtime`) | `4.9.0` |
| Mule Maven Plugin | `org.mule.tools.maven:mule-maven-plugin:4.3.1` |
| HTTP Connector | `org.mule.connectors:mule-http-connector:1.10.0` |
| Test Stack | JUnit Jupiter `6.0.3`, Testcontainers `1.21.4`, JDK `HttpClient` |
