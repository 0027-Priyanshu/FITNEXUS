package com.example.fitnexus.model;

import java.util.Map;

public class ApiErrorResponse {
    public boolean success;
    public int status;
    public String error;
    public String message;
    public String path;
    public String timestampIst;
    public Map<String, String> fieldErrors;
}
