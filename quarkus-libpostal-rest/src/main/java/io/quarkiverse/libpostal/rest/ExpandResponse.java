package io.quarkiverse.libpostal.rest;

import java.util.List;

public class ExpandResponse {

    private String address;
    private List<String> expansions;

    public ExpandResponse() {
    }

    public ExpandResponse(String address, List<String> expansions) {
        this.address = address;
        this.expansions = expansions;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public List<String> getExpansions() {
        return expansions;
    }

    public void setExpansions(List<String> expansions) {
        this.expansions = expansions;
    }
}
