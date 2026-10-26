package com.byteurl.shared;

public class NotFoundException extends ByteUrlException {

    public NotFoundException(String errorCode, String message) {
        super(errorCode, message);
    }
}
