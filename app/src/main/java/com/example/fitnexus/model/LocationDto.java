package com.example.fitnexus.model;

public class LocationDto {
    public long id;
    public String code;
    public String name;
    public String studioType;
    public String city;
    public String state;
    public String pincode;
    public String timezone;
    public int totalCapacity;
    public String status;

    public String getDisplayLabel() {
        if (city != null && !city.isEmpty()) {
            return name + " (" + city + ")";
        }
        return name != null ? name : code;
    }
}
