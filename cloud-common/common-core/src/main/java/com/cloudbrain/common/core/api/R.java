package com.cloudbrain.common.core.api;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Unified API response envelope across all Cloud Brain microservices.
 * Convention: code == 0 indicates success; non-zero indicates business or system error.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class R<T> {

    public static final int CODE_SUCCESS = 0;
    public static final int CODE_BAD_REQUEST = 400;
    public static final int CODE_UNAUTHORIZED = 401;
    public static final int CODE_FORBIDDEN = 403;
    public static final int CODE_NOT_FOUND = 404;
    public static final int CODE_CONFLICT = 409;
    public static final int CODE_INTERNAL_ERROR = 500;

    private int code;
    private String message;
    private T data;
    private long timestamp;

    public static <T> R<T> ok() {
        return new R<>(CODE_SUCCESS, "success", null, Instant.now().toEpochMilli());
    }

    public static <T> R<T> ok(T data) {
        return new R<>(CODE_SUCCESS, "success", data, Instant.now().toEpochMilli());
    }

    public static <T> R<T> ok(String message, T data) {
        return new R<>(CODE_SUCCESS, message, data, Instant.now().toEpochMilli());
    }

    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null, Instant.now().toEpochMilli());
    }

    public static <T> R<T> fail(String message) {
        return fail(CODE_BAD_REQUEST, message);
    }

    public boolean isSuccess() {
        return this.code == CODE_SUCCESS;
    }
}
