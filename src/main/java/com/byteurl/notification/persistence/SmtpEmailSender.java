package com.byteurl.notification.persistence;

import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailTemplate;
import com.byteurl.notification.application.EmailTemplateRenderer;
import com.byteurl.notification.application.NotificationProperties;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
public class SmtpEmailSender {

    private final JavaMailSender mailSender;
    private final EmailTemplateRenderer renderer;
    private final NotificationProperties properties;

    public SmtpEmailSender(
            JavaMailSender mailSender,
            EmailTemplateRenderer renderer,
            NotificationProperties properties) {
        this.mailSender = mailSender;
        this.renderer = renderer;
        this.properties = properties;
    }

    public void send(EmailMessage message) throws Exception {
        EmailTemplate template = message.template();
        EmailTemplateRenderer.RenderedEmail rendered = renderer.render(message);
        var mime = mailSender.createMimeMessage();
        var helper = new MimeMessageHelper(mime, true, "UTF-8");
        helper.setFrom(properties.fromAddress(), properties.fromName());
        helper.setTo(message.recipient());
        helper.setSubject(template.subject());
        helper.setText(rendered.text(), rendered.html());
        mailSender.send(mime);
    }
}
