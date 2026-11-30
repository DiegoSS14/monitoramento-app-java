package dev.logcontext.starter;

import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/log-context/v1")
final class LogContextController {
    private final LogContextProperties properties;
    private final LogContextState state;
    private final EventBuffer buffer;

    LogContextController(LogContextProperties properties, LogContextState state, EventBuffer buffer) {
        this.properties = properties;
        this.state = state;
        this.buffer = buffer;
    }

    @GetMapping(value = "/info", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> info(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        authorize(authorization);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                .body(ProtocolJson.bytes(state.info()));
    }

    @GetMapping(value = "/events", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> events(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                               @RequestParam(defaultValue = "0") String after,
                                               @RequestParam(defaultValue = "25") String limit,
                                               @RequestParam(required = false) String instanceId) {
        authorize(authorization);
        try {
            long cursor = Long.parseLong(after);
            int pageSize = Integer.parseInt(limit);
            UUID requested = instanceId == null ? null : UUID.fromString(instanceId);
            if (cursor < 0 || pageSize < 1 || pageSize > 100) throw new IllegalArgumentException();
            if (cursor > 0 && requested == null) {
                return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
                        .contentType(MediaType.APPLICATION_JSON).build();
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                    .body(ProtocolJson.bytes(buffer.batch(state.applicationId(), cursor, pageSize, requested)));
        } catch (EventBuffer.StaleInstanceException exception) {
            return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
                    .contentType(MediaType.APPLICATION_JSON).build();
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private void authorize(String authorization) {
        if (!IntegrationAuthentication.authorized(properties.getIntegrationToken(), authorization)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> safeHttpError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_JSON).build();
    }

}
