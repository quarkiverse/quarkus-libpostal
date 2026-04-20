package io.quarkiverse.libpostal.it;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class AddressResourceTest {

    @Test
    public void testParseAddress() {
        given()
                .queryParam("address", "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA")
                .when().get("/address/parse")
                .then()
                .statusCode(200)
                .body("house_number", is("781"))
                .body("road", is("franklin ave"))
                .body("city", is("nyc"));
    }

    @Test
    public void testParseAddressWithHints() {
        given()
                .queryParam("address", "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA")
                .queryParam("language", "en")
                .queryParam("country", "us")
                .when().get("/address/parse")
                .then()
                .statusCode(200)
                .body("house_number", is("781"));
    }

    @Test
    public void testExpandAddress() {
        given()
                .queryParam("address", "781 Franklin Ave")
                .when().get("/address/expand")
                .then()
                .statusCode(200)
                .body("$", hasSize(greaterThan(0)));
    }

    @Test
    public void testParseAddressPost() {
        given()
                .contentType("text/plain")
                .body("781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA")
                .when().post("/address/parse")
                .then()
                .statusCode(200)
                .body("house_number", is("781"));
    }

    @Test
    public void testExpandAddressPost() {
        given()
                .contentType("text/plain")
                .body("781 Franklin Ave")
                .when().post("/address/expand")
                .then()
                .statusCode(200)
                .body("$", hasSize(greaterThan(0)));
    }
}
