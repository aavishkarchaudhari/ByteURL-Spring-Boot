package com.byteurl.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * Resolves the client IP using only the servlet container's remote address (which integrates with
 * Spring's framework forwarded-headers handling when enabled). Never inspects raw proxy headers
 * directly.
 */
@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest request) {
        if (request == null) return null;
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr == null || remoteAddr.isBlank()) ? null : remoteAddr;
    }
}
