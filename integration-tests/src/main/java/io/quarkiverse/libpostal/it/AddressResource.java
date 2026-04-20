package io.quarkiverse.libpostal.it;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import io.quarkiverse.libpostal.LibPostal;

@Path("/address")
@ApplicationScoped
public class AddressResource {

    @GET
    @Path("/parse")
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, String> parseAddress(
            @QueryParam("address") String address,
            @QueryParam("language") String language,
            @QueryParam("country") String country) {

        if (language != null || country != null) {
            return LibPostal.parseAddress(address, language, country);
        }
        return LibPostal.parseAddress(address);
    }

    @GET
    @Path("/expand")
    @Produces(MediaType.APPLICATION_JSON)
    public String[] expandAddress(@QueryParam("address") String address) {
        return LibPostal.expandAddress(address);
    }

    @POST
    @Path("/parse")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, String> parseAddressPost(String address) {
        return LibPostal.parseAddress(address);
    }

    @POST
    @Path("/expand")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.APPLICATION_JSON)
    public String[] expandAddressPost(String address) {
        return LibPostal.expandAddress(address);
    }
}
