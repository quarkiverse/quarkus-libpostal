package io.quarkiverse.libpostal.rest;

public class AddressRequest {

    private String address;

    public AddressRequest() {
    }

    public AddressRequest(String address) {
        this.address = address;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }
}
