package com.byteurl.notification;

public enum EmailTemplate {
    VERIFY_EMAIL("Verify your ByteURL email address", "verify-email"),
    PASSWORD_RESET("Reset your ByteURL password", "password-reset"),
    PASSWORD_CHANGED("Your ByteURL password was changed", "password-changed"),
    INVITATION("You have been invited to a ByteURL workspace", "invitation");

    private final String subject;
    private final String viewName;

    EmailTemplate(String subject, String viewName) {
        this.subject = subject;
        this.viewName = viewName;
    }

    public String subject() {
        return subject;
    }

    public String viewName() {
        return viewName;
    }
}
