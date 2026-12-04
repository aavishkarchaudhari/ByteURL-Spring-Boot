package com.byteurl.redirect;

import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NoOpClickEventPublisher implements ClickEventPublisher {
    @Override
    public void publish(ClickEvent event) {
        // Analytics persistence is deferred to Phase 3.
    }
}
