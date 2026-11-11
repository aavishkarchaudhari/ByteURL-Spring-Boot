package com.byteurl.link;

import com.byteurl.shared.BadRequestException;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class UrlNormalizer {
    private static final int MAX_LENGTH = 2048;

    public String normalize(String input, String shortBaseUrl) {
        if (input == null) throw invalid("destinationUrl is required");
        if (input.chars().anyMatch(Character::isISOControl)) {
            throw invalid("destinationUrl cannot contain control characters");
        }
        String value = input.trim();
        if (value.length() > MAX_LENGTH)
            throw invalid("destinationUrl must be at most 2048 characters");
        if (value.chars()
                .anyMatch(ch -> Character.isISOControl(ch) || Character.isWhitespace(ch))) {
            throw invalid("destinationUrl cannot contain whitespace or control characters");
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme == null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                throw invalid("destinationUrl must use HTTP or HTTPS");
            }
            String authority = uri.getRawAuthority();
            if (uri.isOpaque()
                    || authority == null
                    || authority.isBlank()
                    || uri.getRawUserInfo() != null
                    || authority.contains("@")) {
                throw invalid(
                        "destinationUrl must have a host and cannot contain user information");
            }
            String rawHost;
            int parsedPort = uri.getPort();
            if (authority.startsWith("[")) {
                int end = authority.indexOf(']');
                if (end < 0) throw invalid("destinationUrl has an invalid host");
                rawHost = authority.substring(1, end);
                if (end + 1 < authority.length()) {
                    if (authority.charAt(end + 1) != ':')
                        throw invalid("destinationUrl has an invalid authority");
                    parsedPort = Integer.parseInt(authority.substring(end + 2));
                }
            } else {
                int colon = authority.lastIndexOf(':');
                if (colon >= 0) {
                    if (authority.indexOf(':') != colon)
                        throw invalid("IPv6 hosts must be bracketed");
                    rawHost = authority.substring(0, colon);
                    parsedPort = Integer.parseInt(authority.substring(colon + 1));
                } else rawHost = authority;
            }
            if (rawHost.isBlank()) throw invalid("destinationUrl must include a host");
            String host =
                    rawHost.contains(":")
                            ? rawHost.toLowerCase(Locale.ROOT)
                            : IDN.toASCII(rawHost, IDN.USE_STD3_ASCII_RULES)
                                    .toLowerCase(Locale.ROOT);
            String ownHost = URI.create(shortBaseUrl).getHost();
            String normalizedOwnHost =
                    ownHost == null
                            ? null
                            : ownHost.contains(":")
                                    ? ownHost.toLowerCase(Locale.ROOT)
                                    : IDN.toASCII(ownHost, IDN.USE_STD3_ASCII_RULES)
                                            .toLowerCase(Locale.ROOT);
            if (normalizedOwnHost != null && host.equalsIgnoreCase(normalizedOwnHost)) {
                throw invalid("destinationUrl cannot point to ByteURL's short-link host");
            }
            int port = parsedPort;
            if (port < -1 || port == 0 || port > 65535)
                throw invalid("destinationUrl has an invalid port");
            if ((scheme.equalsIgnoreCase("http") && port == 80)
                    || (scheme.equalsIgnoreCase("https") && port == 443)) port = -1;
            String authorityHost = host.contains(":") ? "[" + host + "]" : host;
            StringBuilder normalizedValue =
                    new StringBuilder(scheme.toLowerCase(Locale.ROOT))
                            .append("://")
                            .append(authorityHost);
            if (port >= 0) normalizedValue.append(':').append(port);
            if (uri.getRawPath() != null) normalizedValue.append(uri.getRawPath());
            if (uri.getRawQuery() != null) normalizedValue.append('?').append(uri.getRawQuery());
            if (uri.getRawFragment() != null)
                normalizedValue.append('#').append(uri.getRawFragment());
            URI normalized = new URI(normalizedValue.toString());
            String result = normalized.toASCIIString();
            if (result.length() > MAX_LENGTH)
                throw invalid("destinationUrl must be at most 2048 characters");
            return result;
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw invalid("destinationUrl is not a valid HTTP or HTTPS URL");
        }
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException("LINK_URL_INVALID", message);
    }
}
