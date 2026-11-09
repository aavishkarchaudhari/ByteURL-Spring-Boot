package com.byteurl.notification.application;

import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailTemplate;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

@Component
public class EmailTemplateRenderer {

    private final SpringTemplateEngine templateEngine;
    private final SpringTemplateEngine textTemplateEngine;
    private final NotificationProperties properties;

    public EmailTemplateRenderer(
            @org.springframework.beans.factory.annotation.Qualifier("emailHtmlTemplateEngine")
                    SpringTemplateEngine templateEngine,
            @org.springframework.beans.factory.annotation.Qualifier("emailTextTemplateEngine")
                    SpringTemplateEngine textTemplateEngine,
            NotificationProperties properties) {
        this.templateEngine = templateEngine;
        this.textTemplateEngine = textTemplateEngine;
        this.properties = properties;
    }

    public RenderedEmail render(EmailMessage message) {
        Map<String, Object> variables = new HashMap<>(message.variables());
        if (message.template() == EmailTemplate.VERIFY_EMAIL
                || message.template() == EmailTemplate.PASSWORD_RESET) {
            String token = String.valueOf(variables.getOrDefault("token", ""));
            String path =
                    message.template() == EmailTemplate.VERIFY_EMAIL
                            ? "/verify-email?token="
                            : "/reset-password?token=";
            variables.put("actionLink", properties.frontendBaseUrl() + path + token);
        }
        Context context = new Context();
        context.setVariables(variables);
        return new RenderedEmail(
                templateEngine.process(message.template().viewName(), context),
                textTemplateEngine.process(message.template().viewName(), context));
    }

    public record RenderedEmail(String html, String text) {}
}
