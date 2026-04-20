# quarkus-libpostal-rest - REST Application

**Artifact:** `quarkus-libpostal-rest`
**Packaging:** JAR (Quarkus application)

## Purpose

A standalone Quarkus REST application that exposes libpostal address parsing and expansion functionality through JSON-based HTTP endpoints. Includes health checks and Prometheus metrics for production observability.

## Architecture

```
quarkus-libpostal-rest/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/io/quarkiverse/libpostal/rest/
    │   │   ├── AddressResource.java       # REST endpoints
    │   │   ├── AddressRequest.java        # Request DTO
    │   │   ├── ParseResponse.java         # Parse response DTO
    │   │   ├── ExpandResponse.java        # Expand response DTO
    │   │   ├── CombinedResponse.java      # Combined response DTO
    │   │   └── LibPostalHealthCheck.java  # Readiness health check
    │   └── resources/
    │       └── application.properties     # Configuration
    └── test/java/io/quarkiverse/libpostal/rest/
        ├── AddressResourceTest.java       # JVM mode tests
        └── NativeAddressResourceIT.java   # Native mode integration tests
```

## REST API

### POST /address/parse

Parses an address into labeled components.

**Request:**
```bash
curl -X POST http://localhost:8080/address/parse \
  -H 'Content-Type: application/json' \
  -d '{"address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"}'
```

**Response:**
```json
{
  "address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA",
  "components": {
    "house_number": "781",
    "road": "franklin ave",
    "suburb": "crown heights",
    "city_district": "brooklyn",
    "city": "nyc",
    "state": "ny",
    "postcode": "11216",
    "country": "usa"
  }
}
```

### POST /address/expand

Expands an address into normalized variations (abbreviation expansion, transliteration, etc.).

**Request:**
```bash
curl -X POST http://localhost:8080/address/expand \
  -H 'Content-Type: application/json' \
  -d '{"address": "123 Main St Apt 4"}'
```

**Response:**
```json
{
  "address": "123 Main St Apt 4",
  "expansions": [
    "123 main street apartment 4",
    "123 main street apt 4"
  ]
}
```

### POST /address/combined

Performs both parse and expand in a single call.

**Request:**
```bash
curl -X POST http://localhost:8080/address/combined \
  -H 'Content-Type: application/json' \
  -d '{"address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"}'
```

**Response:**
```json
{
  "address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA",
  "components": {
    "house_number": "781",
    "road": "franklin ave",
    "suburb": "crown heights",
    "city_district": "brooklyn",
    "city": "nyc",
    "state": "ny",
    "postcode": "11216",
    "country": "usa"
  },
  "expansions": [
    "781 franklin avenue crown heights brooklyn nyc ny 11216 usa",
    "781 franklin ave crown heights brooklyn nyc ny 11216 usa"
  ]
}
```

### GET /q/health/ready

Readiness health check that verifies libpostal is operational by performing a quick parse.

**Response:**
```json
{
  "status": "UP",
  "checks": [
    {
      "name": "libpostal",
      "status": "UP",
      "data": { "status": "operational" }
    }
  ]
}
```

### GET /q/metrics

Prometheus-format metrics endpoint. After making requests, the following metrics are available:

| Metric | Type | Description |
|--------|------|-------------|
| `libpostal_parse_count_total` | Counter | Total parse requests |
| `libpostal_parse_timer_seconds` | Timer | Parse request duration |
| `libpostal_expand_count_total` | Counter | Total expand requests |
| `libpostal_expand_timer_seconds` | Timer | Expand request duration |
| `libpostal_combined_count_total` | Counter | Total combined requests |
| `libpostal_combined_timer_seconds` | Timer | Combined request duration |

## Configuration

`application.properties`:

```properties
quarkus.application.name=quarkus-libpostal-rest
quarkus.libpostal.data-dir=/path/to/libpostal/data
quarkus.micrometer.enabled=true
quarkus.micrometer.export.prometheus.enabled=true
```

| Property | Description |
|----------|-------------|
| `quarkus.libpostal.data-dir` | Path to libpostal data files (required if not using default location) |
| `quarkus.micrometer.enabled` | Enable Micrometer metrics |
| `quarkus.micrometer.export.prometheus.enabled` | Enable Prometheus metrics export at `/q/metrics` |

## Dependencies

- `quarkus-libpostal` - The libpostal Quarkus extension
- `quarkus-rest` - RESTEasy Reactive
- `quarkus-rest-jackson` - JSON serialization via Jackson
- `quarkus-smallrye-health` - MicroProfile Health (readiness probe)
- `quarkus-micrometer-registry-prometheus` - Micrometer with Prometheus export
- `quarkus-junit5` + `rest-assured` (test scope)

## Running

### JVM Mode

```bash
# Build and test
mvn clean package

# Run
java -jar target/quarkus-app/quarkus-run.jar

# Or use dev mode (hot reload)
mvn quarkus:dev
```

Startup time: ~5.4 seconds (includes libpostal data loading)

### Native Mode (GraalVM)

Requires GraalVM JDK 21 as `JAVA_HOME`.

```bash
# Build native image
mvn clean package -Dnative

# Run the native binary
./target/quarkus-libpostal-rest-1.1.4-runner
```

Native binary size: ~62.5 MB
Startup time: ~6.2 seconds (dominated by libpostal data loading)

## Testing

### JVM Tests

```bash
mvn test
```

Runs 5 tests:
1. `testParseEndpoint` - Validates parse returns address and components with house_number
2. `testExpandEndpoint` - Validates expand returns address and non-empty expansions list
3. `testCombinedEndpoint` - Validates combined returns address, components, and expansions
4. `testHealthEndpoint` - Validates `/q/health/ready` returns UP with libpostal check
5. `testMetricsEndpoint` - Validates `/q/metrics` includes parse counter and timer metrics

### Native Integration Tests

```bash
mvn clean verify -Dnative
```

Builds the native image and runs the same 5 tests against the native binary using `@QuarkusIntegrationTest`.

## Components

### AddressResource

JAX-RS resource at `/address` with three POST endpoints. Each endpoint:
1. Starts a `Timer.Sample` for duration tracking
2. Increments a request counter
3. Calls the appropriate `LibPostal` method
4. Returns a typed response DTO
5. Stops the timer in a `finally` block

### LibPostalHealthCheck

`@Readiness` health check that attempts `LibPostal.parseAddress("123 Main St")`. Returns UP if the parse succeeds with a non-empty result, DOWN otherwise. This verifies that both the JNI bridge and libpostal's data files are loaded and functional.

### DTOs

- **AddressRequest** - Input: `{ "address": "..." }`
- **ParseResponse** - Output: `{ "address": "...", "components": {...} }`
- **ExpandResponse** - Output: `{ "address": "...", "expansions": [...] }`
- **CombinedResponse** - Output: `{ "address": "...", "components": {...}, "expansions": [...] }`
