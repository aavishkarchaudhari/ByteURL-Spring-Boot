package com.byteurl.shared;

public class ForbiddenException extends ByteUrlException {

    public ForbiddenException(String errorCode, String message) {
        super(errorCode, message);
    }
}
