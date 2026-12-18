package com.cloudbrain.common.core.exception;

import com.cloudbrain.common.core.api.R;
import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {

    private final int code;
    private final int httpStatus;

    public BusinessException(String message) {
        this(R.CODE_BAD_REQUEST, 400, message);
    }

    public BusinessException(int code, String message) {
        this(code, resolveHttpStatus(code), message);
    }

    public BusinessException(int code, int httpStatus, String message) {
        super(message);
        this.code = code;
        this.httpStatus = httpStatus;
    }

    private static int resolveHttpStatus(int code) {
        if (code == 401 || code == 403 || code == 404 || code == 409 || code == 429 || code == 500 || code == 502 || code == 503) {
            return code;
        }
        return 400;
    }
}
