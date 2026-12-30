package com.byteurl.notification;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public enum EmailTemplate {
    PASSWORD_RESET("Reset your ByteURL password", "password-reset"),
    PASSWORD_CHANGED("Your ByteURL password was changed", "password-changed"),
    INVITATION("You have been invited to a ByteURL workspace", "invitation");

    private final String subject;
    private final String viewName;

    EmailTemplate(String subject, String viewName) {
        this.subject = subject;
        this.viewName = viewName;
    }
}
