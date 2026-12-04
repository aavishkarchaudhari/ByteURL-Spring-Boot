package com.byteurl.redirect;

import org.springframework.stereotype.Component;

@Component
public class NoOpClickEventPublisher implements ClickEventPublisher {
    @Override
    public void publish(ClickEvent event) {
        // Analytics persistence is deferred to Phase 3.
    }
}
