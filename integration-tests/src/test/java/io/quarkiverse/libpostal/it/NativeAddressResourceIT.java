package io.quarkiverse.libpostal.it;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Runs the SAME tests as AddressResourceTest but against the native executable.
 * Inheriting from the JVM test class ensures identical test coverage.
 */
@QuarkusIntegrationTest
public class NativeAddressResourceIT extends AddressResourceTest {
    // No additional code needed. Inherits all @Test methods.
}
