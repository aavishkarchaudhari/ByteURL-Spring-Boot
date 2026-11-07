package com.byteurl.notification.application;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

@Configuration
public class NotificationConfiguration {

    @Bean("emailHtmlTemplateEngine")
    @Primary
    SpringTemplateEngine emailHtmlTemplateEngine() {
        var htmlResolver = new ClassLoaderTemplateResolver();
        htmlResolver.setPrefix("templates/email/");
        htmlResolver.setSuffix(".html");
        htmlResolver.setTemplateMode("HTML");
        htmlResolver.setCharacterEncoding("UTF-8");
        htmlResolver.setCacheable(false);
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(htmlResolver);
        return engine;
    }

    @Bean("emailTextTemplateEngine")
    SpringTemplateEngine emailTextTemplateEngine() {
        var textResolver = new ClassLoaderTemplateResolver();
        textResolver.setPrefix("templates/email/");
        textResolver.setSuffix(".txt");
        textResolver.setTemplateMode("TEXT");
        textResolver.setCharacterEncoding("UTF-8");
        textResolver.setCacheable(false);
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(textResolver);
        return engine;
    }

    @Bean(destroyMethod = "close")
    ExecutorService notificationExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
