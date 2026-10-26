package com.byteurl.shared;

public class ValidationException extends ByteUrlException {

    public ValidationException(String errorCode, String message) {
        super(errorCode, message);
    }
}
