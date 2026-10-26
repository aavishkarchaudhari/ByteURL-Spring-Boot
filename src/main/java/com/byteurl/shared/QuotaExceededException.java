package com.byteurl.shared;

public class QuotaExceededException extends ByteUrlException {

    public QuotaExceededException(String errorCode, String message) {
        super(errorCode, message);
    }
}
