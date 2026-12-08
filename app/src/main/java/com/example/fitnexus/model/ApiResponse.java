package com.example.fitnexus.model;

public class ApiResponse<T> {
    public boolean success;
    public String timestampIst;
    public String timezone;
    public T data;
}
