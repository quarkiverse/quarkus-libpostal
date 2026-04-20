package io.quarkiverse.libpostal.rest;

import java.util.List;
import java.util.Map;

public class CombinedResponse {

    private String address;
    private Map<String, String> components;
    private List<String> expansions;

    public CombinedResponse() {
    }

    public CombinedResponse(String address, Map<String, String> components, List<String> expansions) {
        this.address = address;
        this.components = components;
        this.expansions = expansions;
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

    public List<String> getExpansions() {
        return expansions;
    }

    public void setExpansions(List<String> expansions) {
        this.expansions = expansions;
    }
}
