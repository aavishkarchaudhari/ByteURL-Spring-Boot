package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.byteurl.shared.ReservedWordsProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.transaction.PlatformTransactionManager;

class LinkListUnitTests {

    @Test
    void skipsSearchForNullOrBlankQueryAndEscapesWildcards() {
        LinkRepository repository = mock(LinkRepository.class);
        when(repository.findOwned(any(), any(), any())).thenReturn(new PageImpl<>(List.of()));
        when(repository.search(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        LinkService service =
                new LinkService(
                        repository,
                        mock(ShortCodeGenerator.class),
                        new UrlNormalizer(),
                        new LinkProperties(
                                java.util.Base64.getEncoder()
                                        .encodeToString("unit-test-link-key-16bytes".getBytes()),
                                500),
                        new ReservedWordsProperties(List.of()),
                        mock(ApplicationEventPublisher.class),
                        "http://localhost:8080",
                        Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC),
                        mock(JdbcOperations.class),
                        mock(PlatformTransactionManager.class));

        UUID userId = UUID.randomUUID();
        service.list(userId, 0, 20, "createdAt", "desc", null, null);
        service.list(userId, 0, 20, "createdAt", "desc", null, "");
        service.list(userId, 0, 20, "createdAt", "desc", null, "   ");

        verify(repository, times(3)).findOwned(eq(userId), eq(null), any(Pageable.class));
        verify(repository, never()).search(any(), any(), any(), any());

        service.list(userId, 0, 20, "createdAt", "desc", null, "A\\B%C_D");
        verify(repository)
                .search(eq(userId), eq(null), eq("%a\\\\b\\%c\\_d%"), any(Pageable.class));
        assertThat(LinkService.escapeLikePattern("TeSt_%\\")).isEqualTo("%test\\_\\%\\\\%");
    }
}
