package com.byteurl.shared;

public class BadRequestException extends ByteUrlException {

    public BadRequestException(String errorCode, String message) {
        super(errorCode, message);
    }
}
