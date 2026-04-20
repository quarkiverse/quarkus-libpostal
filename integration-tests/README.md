# integration-tests - Extension Integration Tests

**Artifact:** `quarkus-libpostal-integration-tests`
**Packaging:** JAR (Quarkus application for testing)

## Purpose

This module provides integration tests for the `quarkus-libpostal` extension itself. It exercises the LibPostal Java API through REST endpoints, verifying that the extension correctly loads the JNI bridge, initializes libpostal, and performs address parsing and expansion in both JVM and native modes.

This module is separate from `quarkus-libpostal-rest` and serves as a minimal test harness for the extension rather than a production application.

## Architecture

```
integration-tests/
├── pom.xml
└── src/
    ├── main/java/io/quarkiverse/libpostal/it/
    │   └── AddressResource.java         # Minimal REST endpoints for testing
    └── test/java/io/quarkiverse/libpostal/it/
        └── AddressResourceTest.java     # JVM mode tests
```

## Activation

This module is only included in the reactor build when the `integration-tests` profile is activated:

```bash
mvn clean install -Dintegration-tests
```

It is not built during a normal `mvn clean install`.

## REST Endpoints (Test Only)

The test `AddressResource` provides four endpoints:

| Method | Path | Content Type | Description |
|--------|------|-------------|-------------|
| GET | `/address/parse?address=...` | JSON | Parse with optional `language` and `country` query params |
| GET | `/address/expand?address=...` | JSON | Expand address |
| POST | `/address/parse` | text/plain | Parse from plain text body |
| POST | `/address/expand` | text/plain | Expand from plain text body |

These endpoints directly call `LibPostal.parseAddress()` and `LibPostal.expandAddress()` and return the raw results (no wrapper DTOs).

## Tests

### JVM Mode (AddressResourceTest)

5 test cases using `@QuarkusTest` and REST Assured:

1. **testParseAddress** - GET parse with query param, validates house_number, road, and city components
2. **testParseAddressWithHints** - GET parse with `language=en` and `country=us` hints
3. **testExpandAddress** - GET expand, validates non-empty result array
4. **testParseAddressPost** - POST parse with plain text body
5. **testExpandAddressPost** - POST expand with plain text body

### Native Mode

To run against a GraalVM native image:

```bash
mvn clean verify -Dintegration-tests -Dnative
```

This builds the native image and runs the integration tests against the native binary via the `maven-failsafe-plugin`.

## Dependencies

- `quarkus-libpostal` - The extension under test
- `quarkus-rest` - REST endpoint support
- `quarkus-rest-jackson` - JSON serialization
- `quarkus-junit5` + `rest-assured` (test scope)

## Building

```bash
# JVM tests only
mvn clean test -Dintegration-tests

# JVM + native tests
mvn clean verify -Dintegration-tests -Dnative
```
