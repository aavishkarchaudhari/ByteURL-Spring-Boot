package com.byteurl.notification;

import java.util.Map;

public record EmailMessage(
        String recipient, EmailTemplate template, Map<String, Object> variables) {

    public EmailMessage {
        variables = Map.copyOf(variables);
    }
}
