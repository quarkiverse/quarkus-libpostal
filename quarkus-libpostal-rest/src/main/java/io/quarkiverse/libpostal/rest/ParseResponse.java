package io.quarkiverse.libpostal.rest;

import java.util.Map;

public class ParseResponse {

    private String address;
    private Map<String, String> components;

    public ParseResponse() {
    }

    public ParseResponse(String address, Map<String, String> components) {
        this.address = address;
        this.components = components;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public Map<String, String> getComponents() {
        return components;
    }

    public void setComponents(Map<String, String> components) {
        this.components = components;
    }
}
