package com.byteurl.shared;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.reserved")
public record ReservedWordsProperties(List<String> words) {

    public ReservedWordsProperties {
        words =
                words == null
                        ? List.of()
                        : List.copyOf(
                                words.stream()
                                        .filter(word -> word != null && !word.isBlank())
                                        .map(word -> word.trim().toLowerCase(Locale.ROOT))
                                        .distinct()
                                        .toList());
    }

    public Set<String> normalizedSet() {
        return Set.copyOf(words);
    }

    public boolean isReserved(String candidate) {
        if (candidate == null || candidate.isBlank()) return false;
        return normalizedSet().contains(candidate.toLowerCase(Locale.ROOT));
    }
}
