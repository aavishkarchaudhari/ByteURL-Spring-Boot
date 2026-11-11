package com.byteurl.link;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

public interface LinkOperations {
    LinkDtos.Response create(UUID userId, LinkDtos.CreateRequest request);

    LinkDtos.PageResponse list(
            UUID userId,
            int page,
            int size,
            String sortBy,
            String direction,
            String status,
            String q);

    LinkDtos.Response get(UUID userId, UUID id);

    LinkDtos.Response patch(UUID userId, UUID id, JsonNode patch);

    void delete(UUID userId, UUID id);
}
