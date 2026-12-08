package com.example.fitnexus.data;

public final class Result<T> {

    public enum ErrorType {
        NONE,
        OFFLINE,
        API_ERROR,
        PARSE_OR_UNKNOWN
    }

    private final T data;
    private final ErrorType errorType;
    private final int httpStatus;
    private final String errorCode;
    private final String message;

    private Result(T data, ErrorType errorType, int httpStatus, String errorCode, String message) {
        this.data = data;
        this.errorType = errorType;
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
        this.message = message;
    }

    public static <T> Result<T> success(T data) {
        return new Result<>(data, ErrorType.NONE, 200, null, null);
    }

    public static <T> Result<T> offline(String message) {
        return new Result<>(null, ErrorType.OFFLINE, 0, "OFFLINE", message);
    }

    public static <T> Result<T> apiError(int httpStatus, String errorCode, String message) {
        return new Result<>(null, ErrorType.API_ERROR, httpStatus, errorCode, message);
    }

    public static <T> Result<T> unknownError(String message) {
        return new Result<>(null, ErrorType.PARSE_OR_UNKNOWN, 0, "ERROR", message);
    }

    public boolean isSuccess() {
        return errorType == ErrorType.NONE && data != null;
    }

    public boolean isOffline() {
        return errorType == ErrorType.OFFLINE;
    }

    public T getData() {
        return data;
    }

    public ErrorType getErrorType() {
        return errorType;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getMessage() {
        return message;
    }
}
