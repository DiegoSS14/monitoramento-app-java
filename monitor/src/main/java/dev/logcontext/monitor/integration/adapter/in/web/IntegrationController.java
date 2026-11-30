package dev.logcontext.monitor.integration.adapter.in.web;

import dev.logcontext.monitor.integration.application.IntegrationErrorCode;
import dev.logcontext.monitor.integration.application.IntegrationException;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.protocol.HeartbeatRequest;
import dev.logcontext.protocol.RegistrationRequest;
import dev.logcontext.protocol.RegistrationResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/integrations/v1")
public class IntegrationController {
    private final IntegrationUseCases useCases;

    public IntegrationController(IntegrationUseCases useCases) { this.useCases = useCases; }

    @PostMapping(value = "/registrations", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RegistrationResponse> register(@RequestBody RegistrationRequest request,
                                                         @RequestHeader(value = "Authorization", required = false) String authorization,
                                                         HttpServletRequest servletRequest) {
        bounded(servletRequest);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.register(request, authorization));
    }

    @PostMapping(value = "/heartbeats", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> heartbeat(@RequestBody HeartbeatRequest request,
                                          @RequestHeader(value = "Authorization", required = false) String authorization,
                                          HttpServletRequest servletRequest) {
        bounded(servletRequest);
        useCases.heartbeat(request, authorization);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private void bounded(HttpServletRequest request) {
        long size = request.getContentLengthLong();
        if (size > 256 * 1024) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        if (size < 0) throw new ResponseStatusException(HttpStatus.LENGTH_REQUIRED);
    }

    @ExceptionHandler(IntegrationException.class)
    ResponseEntity<Void> integrationError(IntegrationException exception) {
        HttpStatus status = switch (exception.code()) {
            case INVALID_AUTH -> HttpStatus.UNAUTHORIZED;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case APPLICATION_LIMIT, ENABLED_LIMIT -> HttpStatus.CONFLICT;
            case IDENTITY_CONFLICT, INSTANCE_CONFLICT -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();
    }
}
