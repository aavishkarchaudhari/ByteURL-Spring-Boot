package com.byteurl.shared;

public class ConflictException extends ByteUrlException {

    public ConflictException(String errorCode, String message) {
        super(errorCode, message);
    }
}
