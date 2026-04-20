package io.quarkiverse.libpostal.rest;

import java.util.Arrays;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.quarkiverse.libpostal.LibPostal;

@Path("/address")
public class AddressResource {

    @Inject
    MeterRegistry registry;

    @POST
    @Path("/parse")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public ParseResponse parse(AddressRequest request) {
        Timer.Sample sample = Timer.start(registry);
        try {
            registry.counter("libpostal.parse.count").increment();
            Map<String, String> components = LibPostal.parseAddress(request.getAddress());
            return new ParseResponse(request.getAddress(), components);
        } finally {
            sample.stop(registry.timer("libpostal.parse.timer"));
        }
    }

    @POST
    @Path("/expand")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public ExpandResponse expand(AddressRequest request) {
        Timer.Sample sample = Timer.start(registry);
        try {
            registry.counter("libpostal.expand.count").increment();
            String[] expansions = LibPostal.expandAddress(request.getAddress());
            return new ExpandResponse(request.getAddress(), Arrays.asList(expansions));
        } finally {
            sample.stop(registry.timer("libpostal.expand.timer"));
        }
    }

    @POST
    @Path("/combined")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public CombinedResponse combined(AddressRequest request) {
        Timer.Sample sample = Timer.start(registry);
        try {
            registry.counter("libpostal.combined.count").increment();
            Map<String, String> components = LibPostal.parseAddress(request.getAddress());
            String[] expansions = LibPostal.expandAddress(request.getAddress());
            return new CombinedResponse(request.getAddress(), components, Arrays.asList(expansions));
        } finally {
            sample.stop(registry.timer("libpostal.combined.timer"));
        }
    }
}
