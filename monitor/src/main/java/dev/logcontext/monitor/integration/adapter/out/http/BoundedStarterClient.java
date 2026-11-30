package dev.logcontext.monitor.integration.adapter.out.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.logcontext.monitor.integration.application.*;
import dev.logcontext.protocol.*;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

@Component
public final class BoundedStarterClient implements StarterInfoClient {
    private final IntegrationProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public BoundedStarterClient(IntegrationProperties properties, ObjectMapper mapper) {
        this.properties = properties; this.mapper = mapper;
    }
    public InfoResponse info(String url) { return get(url, "/info", InfoResponse.class); }
    public EventBatchResponse events(String url, UUID instanceId, long after, int limit) {
        if (instanceId == null || after < 0 || limit < 1 || limit > 100) throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        EventBatchResponse batch = get(url, "/events?instanceId=" + instanceId + "&after=" + after + "&limit=" + limit, EventBatchResponse.class);
        try {
            StarterInfoClient.validateBatch(batch == null ? null : batch.applicationId(), instanceId, after, limit, batch);
        } catch (IllegalArgumentException invalid) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        }
        if (batch.events().stream().anyMatch(event -> !safePolicyEvent(event))) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        }
        return batch;
    }
    private boolean safePolicyEvent(EventSnapshot event) {
        if (ProtocolV1.CONSERVATIVE_POLICY.equals(event.policyVersion()))
            return "[SUPPRESSED:MESSAGE]".equals(event.message()) && "[SUPPRESSED:LOGGER]".equals(event.logger());
        return ProtocolV1.DETAILED_POLICY.equals(event.policyVersion()) && event.message() != null && event.logger() != null
                && event.message().length() <= ProtocolV1.MAX_MESSAGE_CHARS && event.logger().length() <= 128;
    }
    private <T> T get(String url, String suffix, Class<T> type) {
        try {
            URI base = URI.create(url);
            if (!"http".equals(base.getScheme()) || base.getHost() == null || !properties.isAllowed(base.getHost(), base.getPort())
                    || base.getRawUserInfo() != null || base.getRawQuery() != null || base.getRawFragment() != null
                    || !"/log-context/v1".equals(base.getRawPath())) throw new IntegrationException(IntegrationErrorCode.INVALID_ENDPOINT);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url + suffix)).timeout(Duration.ofSeconds(3))
                    .header("Authorization", "Bearer " + properties.getToken()).header("Accept", "application/json").GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                if (response.statusCode() != 200 || !response.headers().firstValue("Content-Type").orElse("").startsWith("application/json")) {
                    throw new IntegrationException(IntegrationErrorCode.INSTANCE_UNAVAILABLE);
                }
                CompletableFuture<byte[]> read = CompletableFuture.supplyAsync(() -> {
                    try { return input.readNBytes(256 * 1024 + 1); }
                    catch (IOException failure) { throw new CompletionException(failure); }
                });
                byte[] body;
                try { body = read.get(3, TimeUnit.SECONDS); }
                finally { if (!read.isDone()) { input.close(); read.cancel(true); } }
                if (body.length > 256 * 1024) throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
                return mapper.readValue(body, type);
            }
        } catch (IntegrationException e) { throw e; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IntegrationException(IntegrationErrorCode.INSTANCE_UNAVAILABLE); }
        catch (Exception e) { throw new IntegrationException(IntegrationErrorCode.INSTANCE_UNAVAILABLE); }
    }
}
