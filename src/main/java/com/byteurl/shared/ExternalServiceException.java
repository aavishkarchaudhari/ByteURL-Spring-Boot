package com.byteurl.shared;

public class ExternalServiceException extends ByteUrlException {

    public ExternalServiceException(String errorCode, String message) {
        super(errorCode, message);
    }
}
