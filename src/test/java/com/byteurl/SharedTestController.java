package com.byteurl;

import com.byteurl.shared.ConflictException;
import com.byteurl.shared.ExternalServiceException;
import com.byteurl.shared.ForbiddenException;
import com.byteurl.shared.NotFoundException;
import com.byteurl.shared.QuotaExceededException;
import com.byteurl.shared.ValidationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SharedTestController {

    @GetMapping("/errors/{path}")
    void error(@PathVariable String path) {
        throw switch (path) {
            case "not-found" -> new NotFoundException("NOT_FOUND", "safe detail");
            case "conflict" -> new ConflictException("CONFLICT", "safe detail");
            case "validation" -> new ValidationException("VALIDATION", "safe detail");
            case "forbidden" -> new ForbiddenException("FORBIDDEN", "safe detail");
            case "quota" -> new QuotaExceededException("QUOTA", "safe detail");
            case "external" -> new ExternalServiceException("EXTERNAL", "safe detail");
            default -> new IllegalArgumentException("unknown");
        };
    }

    @PostMapping("/validate")
    void validate(@Valid @RequestBody Request request) {}

    @GetMapping("/unexpected")
    void unexpected() {
        throw new IllegalStateException("internal SQL class detail");
    }

    record Request(@NotBlank String name) {}
}
