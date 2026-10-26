package com.byteurl.shared;

public class ByteUrlException extends RuntimeException {

    private final String errorCode;

    public ByteUrlException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
