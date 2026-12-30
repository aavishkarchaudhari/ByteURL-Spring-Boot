package com.byteurl.shared;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public class ByteUrlException extends RuntimeException {

    private final String errorCode;

    public ByteUrlException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
