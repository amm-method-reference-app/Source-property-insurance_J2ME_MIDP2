package com.amm.pi.server.util;

/** A business or validation failure with a stable machine code and a safe, user-facing message. */
public class ServiceException extends Exception {
    private static final long serialVersionUID = 1L;
    private final String code;

    public ServiceException(String code, String message) {
        super(message);
        this.code = code;
    }

    public ServiceException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
