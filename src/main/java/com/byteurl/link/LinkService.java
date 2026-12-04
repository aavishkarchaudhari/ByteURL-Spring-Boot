package com.byteurl.link;

import com.byteurl.shared.BadRequestException;
import com.byteurl.shared.ConflictException;
import com.byteurl.shared.NotFoundException;
import com.byteurl.shared.ReservedWordsProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@Service
public class LinkService implements LinkOperations, LinkLookup {
    private static final int CODE_RETRIES = 5;
    private static final int RESERVED_RETRIES = 20;
    private final LinkRepository repository;
    private final ShortCodeGenerator codeGenerator;
    private final UrlNormalizer urlNormalizer;
    private final LinkProperties properties;
    private final ReservedWordsProperties reservedWords;
    private final ApplicationEventPublisher events;
    private final String shortBaseUrl;
    private final Clock clock;
    private final JdbcOperations jdbc;
    private final TransactionTemplate createTransaction;

    public LinkService(
            LinkRepository repository,
            ShortCodeGenerator codeGenerator,
            UrlNormalizer urlNormalizer,
            LinkProperties properties,
            ReservedWordsProperties reservedWords,
            ApplicationEventPublisher events,
            @Value("${byteurl.short-base-url}") String shortBaseUrl,
            Clock clock,
            JdbcOperations jdbc,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.codeGenerator = codeGenerator;
        this.urlNormalizer = urlNormalizer;
        this.properties = properties;
        this.reservedWords = reservedWords;
        this.events = events;
        this.shortBaseUrl = shortBaseUrl.replaceAll("/+$", "");
        this.clock = clock;
        this.jdbc = jdbc;
        this.createTransaction = new TransactionTemplate(transactionManager);
        this.createTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public LinkDtos.Response create(UUID userId, LinkDtos.CreateRequest request) {
        String destination = urlNormalizer.normalize(request.destinationUrl(), shortBaseUrl);
        Instant expiry = parseExpiry(request.expiresAt());
        Instant now = clock.instant();
        for (int attempt = 0; attempt < CODE_RETRIES; attempt++) {
            try {
                Link link =
                        createTransaction.execute(
                                status -> {
                                    lockUser(userId);
                                    if (repository.countByUserIdAndDeletedAtIsNull(userId)
                                            >= properties.maxPerUser()) {
                                        throw new ConflictException(
                                                "LINK_LIMIT_REACHED",
                                                "The link limit for this account has been reached.");
                                    }
                                    Link entity =
                                            new Link(
                                                    userId,
                                                    nextNonReservedCode(),
                                                    destination,
                                                    request.title(),
                                                    expiry,
                                                    now);
                                    Link saved = repository.saveAndFlush(entity);
                                    publishAfterCommit(saved.code());
                                    return saved;
                                });
                return toResponse(link);
            } catch (DataIntegrityViolationException exception) {
                if (attempt == CODE_RETRIES - 1) throw exception;
            }
        }
        throw new IllegalStateException("Short-code generation retries exhausted");
    }

    public LinkDtos.PageResponse list(
            UUID userId,
            int page,
            int size,
            String sortBy,
            String direction,
            String status,
            String q) {
        if (page < 0)
            throw new BadRequestException("LINK_PAGE_INVALID", "page must be zero or greater");
        if (size < 1 || size > 50)
            throw new BadRequestException(
                    "LINK_PAGE_SIZE_INVALID", "size must be between 1 and 50");
        String field =
                switch (sortBy == null ? "createdAt" : sortBy) {
                    case "createdAt" -> "createdAt";
                    case "updatedAt" -> "updatedAt";
                    case "title" -> "title";
                    case "status" -> "status";
                    default ->
                            throw new BadRequestException(
                                    "LINK_SORT_INVALID", "sortBy is not supported");
                };
        Sort.Direction sortDirection;
        try {
            sortDirection = Sort.Direction.fromString(direction == null ? "desc" : direction);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("LINK_SORT_INVALID", "direction must be asc or desc");
        }
        LinkStatus parsedStatus = parseStatus(status);
        Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, field));
        Page<Link> found =
                q == null || q.isBlank()
                        ? repository.findOwned(userId, parsedStatus, pageable)
                        : repository.search(userId, parsedStatus, escapeLikePattern(q), pageable);
        return new LinkDtos.PageResponse(
                found.getContent().stream().map(this::toResponse).toList(),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    public LinkDtos.Response get(UUID userId, UUID id) {
        return toResponse(findOwned(userId, id));
    }

    @Transactional(readOnly = true)
    @Override
    public Optional<ResolvedLink> findByCode(String code) {
        return repository
                .findByCode(code)
                .map(
                        link ->
                                new ResolvedLink(
                                        link.id(),
                                        link.code(),
                                        link.destinationUrl(),
                                        link.status(),
                                        link.expiresAt(),
                                        link.deletedAt() != null));
    }

    @Transactional
    public LinkDtos.Response patch(UUID userId, UUID id, JsonNode patch) {
        if (patch == null || !patch.isObject())
            throw fieldError("request", "must be a JSON object");
        java.util.Set<String> allowed =
                java.util.Set.of("destinationUrl", "title", "expiresAt", "status", "code");
        patch.properties()
                .forEach(
                        entry -> {
                            String name = entry.getKey();
                            if (!allowed.contains(name)) throw fieldError(name, "is not supported");
                        });
        Link link = findOwned(userId, id);
        String destination = null;
        String title = link.title();
        Instant expiry = link.expiresAt();
        LinkStatus status = null;
        if (patch.has("destinationUrl")) {
            if (!patch.get("destinationUrl").isTextual())
                throw fieldError("destinationUrl", "must be a string");
            destination =
                    urlNormalizer.normalize(patch.get("destinationUrl").asText(), shortBaseUrl);
        }
        if (patch.has("title")) {
            JsonNode value = patch.get("title");
            if (!value.isNull() && (!value.isTextual() || value.asText().length() > 120))
                throw fieldError("title", "must be at most 120 characters");
            title = value.isNull() ? null : value.asText();
        }
        if (patch.has("expiresAt")) {
            JsonNode value = patch.get("expiresAt");
            if (value.isNull()) expiry = null;
            else {
                if (!value.isTextual())
                    throw fieldError("expiresAt", "must be an ISO-8601 UTC timestamp or null");
                expiry = parseExpiry(value.asText());
            }
        }
        if (patch.has("status")) {
            if (!patch.get("status").isTextual())
                throw fieldError("status", "must be ACTIVE or DISABLED");
            status = parseStatus(patch.get("status").asText());
        }
        if (patch.has("code")) throw fieldError("code", "the link code cannot be changed");
        link.update(destination, title, expiry, status, clock.instant());
        Link saved = repository.save(link);
        publishAfterCommit(saved.code());
        return toResponse(saved);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        Link link =
                repository
                        .findByIdAndUserId(id, userId)
                        .orElseThrow(
                                () ->
                                        new NotFoundException(
                                                "LINK_NOT_FOUND", "Link was not found."));
        link.softDelete(clock.instant());
        repository.save(link);
        publishAfterCommit(link.code());
    }

    private void publishAfterCommit(String code) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            events.publishEvent(new LinkChanged(code));
                        }
                    });
        } else {
            events.publishEvent(new LinkChanged(code));
        }
    }

    private String nextNonReservedCode() {
        for (int attempt = 0; attempt < RESERVED_RETRIES; attempt++) {
            String candidate = codeGenerator.nextCode();
            if (!reservedWords.isReserved(candidate)) return candidate;
        }
        throw new IllegalStateException("Unable to generate a non-reserved short code");
    }

    private void lockUser(UUID userId) {
        java.util.List<UUID> rows =
                jdbc.query(
                        "select id from users where id = ? for update",
                        (result, row) -> result.getObject(1, UUID.class),
                        userId);
        if (rows.isEmpty())
            throw new NotFoundException("LINK_OWNER_NOT_FOUND", "Account was not found.");
    }

    private Link findOwned(UUID userId, UUID id) {
        return repository
                .findByIdAndUserIdAndDeletedAtIsNull(id, userId)
                .orElseThrow(() -> new NotFoundException("LINK_NOT_FOUND", "Link was not found."));
    }

    private Instant parseExpiry(String value) {
        if (value == null) return null;
        try {
            if (!value.endsWith("Z"))
                throw new DateTimeParseException("UTC Z required", value, value.length());
            Instant expiry = Instant.parse(value);
            if (!expiry.isAfter(clock.instant()))
                throw new DateTimeParseException("must be in future", value, 0);
            return expiry;
        } catch (DateTimeParseException exception) {
            throw fieldError("expiresAt", "must be a future ISO-8601 UTC timestamp");
        }
    }

    static String escapeLikePattern(String query) {
        return "%"
                + query.toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                + "%";
    }

    private static LinkStatus parseStatus(String value) {
        if (value == null) return null;
        try {
            return LinkStatus.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw fieldError("status", "must be ACTIVE or DISABLED");
        }
    }

    private static BadRequestException fieldError(String field, String message) {
        return new BadRequestException("LINK_FIELD_INVALID", field + ": " + message);
    }

    private LinkDtos.Response toResponse(Link link) {
        return new LinkDtos.Response(
                link.id(),
                link.code(),
                shortBaseUrl + "/" + link.code(),
                link.destinationUrl(),
                link.title(),
                link.status(),
                link.expiresAt(),
                link.createdAt(),
                link.updatedAt());
    }
}
