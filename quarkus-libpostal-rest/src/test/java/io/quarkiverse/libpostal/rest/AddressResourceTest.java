package io.quarkiverse.libpostal.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class AddressResourceTest {

    @Test
    public void testParseEndpoint() {
        given()
                .contentType("application/json")
                .body("{\"address\":\"781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA\"}")
                .when().post("/address/parse")
                .then()
                .statusCode(200)
                .body("address", is("781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"))
                .body("components", notNullValue())
                .body("components.house_number", is("781"));
    }

    @Test
    public void testExpandEndpoint() {
        given()
                .contentType("application/json")
                .body("{\"address\":\"781 Franklin Ave\"}")
                .when().post("/address/expand")
                .then()
                .statusCode(200)
                .body("address", is("781 Franklin Ave"))
                .body("expansions", notNullValue())
                .body("expansions", hasSize(greaterThan(0)));
    }

    @Test
    public void testCombinedEndpoint() {
        given()
                .contentType("application/json")
                .body("{\"address\":\"781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA\"}")
                .when().post("/address/combined")
                .then()
                .statusCode(200)
                .body("address", is("781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"))
                .body("components", notNullValue())
                .body("components.house_number", is("781"))
                .body("expansions", notNullValue())
                .body("expansions", hasSize(greaterThan(0)));
    }

    @Test
    public void testHealthEndpoint() {
        given()
                .when().get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", is("UP"))
                .body("checks.find { it.name == 'libpostal' }.status", is("UP"));
    }

    @Test
    public void testMetricsEndpoint() {
        // Make a call first to generate metrics
        given()
                .contentType("application/json")
                .body("{\"address\":\"123 Main St\"}")
                .when().post("/address/parse")
                .then()
                .statusCode(200);

        // Check prometheus metrics are available
        given()
                .when().get("/q/metrics")
                .then()
                .statusCode(200)
                .body(containsString("libpostal_parse_count_total"))
                .body(containsString("libpostal_parse_timer"));
    }
}
