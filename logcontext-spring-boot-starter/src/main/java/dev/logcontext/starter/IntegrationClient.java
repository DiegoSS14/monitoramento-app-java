package dev.logcontext.starter;

import dev.logcontext.protocol.HeartbeatRequest;
import dev.logcontext.protocol.ProtocolV1;
import dev.logcontext.protocol.RegistrationRequest;
import dev.logcontext.protocol.RegistrationResponse;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** One bounded best-effort worker. No target request or appender thread performs network I/O. */
final class IntegrationClient implements AutoCloseable {
    private final LogContextProperties properties;
    private final LogContextState state;
    private final HttpClient client;
    private final URI monitor;
    private final String advertisedUrl;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();
    private final ScheduledExecutorService executor;
    private int attempt;

    IntegrationClient(LogContextProperties properties, LogContextState state, int port) {
        this.properties = properties;
        this.state = state;
        this.monitor = validateUrl(properties.getMonitorUrl(), false, properties.getAllowedMonitorTargets());
        String url = properties.getAdvertisedBaseUrl();
        if (url == null || url.isBlank()) url = "http://127.0.0.1:" + port + "/log-context/v1";
        this.advertisedUrl = validateUrl(url, true, properties.getAllowedMonitorTargets()).toASCIIString();
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "logcontext-registration");
            thread.setDaemon(true);
            return thread;
        });
    }

    void start() {
        if (closed.get() || !started.compareAndSet(false, true)) return;
        if (!IntegrationAuthentication.validToken(properties.getIntegrationToken()) || state.configurationRequired()) return;
        executor.execute(this::registerAttempt);
    }

    private void registerAttempt() {
        if (closed.get()) return;
        try {
            RegistrationRequest request = new RegistrationRequest(1, properties.getApplicationId(), state.instanceId(),
                    state.info().name(), state.info().basePackage(), state.bootTime(), advertisedUrl,
                    LogContextState.PROTOCOL_VERSION, LogContextState.CAPABILITIES);
            HttpResponse<byte[]> response = post("/integrations/v1/registrations", request);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                RegistrationResponse registration = readRegistration(response.body());
                if (!registration.instanceId().equals(state.instanceId())) throw new IllegalArgumentException("Wrong instance");
                if (!registration.applicationId().equals(state.applicationId())) {
                    throw new IllegalArgumentException("Wrong application identity");
                }
                if (registration.accepted()) {
                    attempt = 0;
                    schedule(this::heartbeat, 10_000);
                    return;
                }
            }
        } catch (Exception failure) {
            state.captureFailure();
        }
        schedule(this::registerAttempt, retryDelayMillis(attempt++));
    }

    private void heartbeat() {
        if (closed.get()) return;
        try {
            HeartbeatRequest request = new HeartbeatRequest(1, properties.getApplicationId(), state.instanceId(),
                    state.bootTime(), advertisedUrl, LogContextState.PROTOCOL_VERSION);
            HttpResponse<byte[]> response = post("/integrations/v1/heartbeats", request);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                schedule(this::heartbeat, 10_000);
                return;
            }
        } catch (Exception failure) {
            state.captureFailure();
        }
        attempt = 0;
        schedule(this::registerAttempt, retryDelayMillis(attempt++));
    }

    static long retryDelayMillis(int attempt) {
        long base = Math.min(48_000, 1000L << Math.min(Math.max(attempt, 0), 6));
        return base + ThreadLocalRandom.current().nextLong(base / 4 + 1);
    }

    private void schedule(Runnable task, long delay) {
        synchronized (closed) {
            if (!closed.get()) executor.schedule(task, delay, TimeUnit.MILLISECONDS);
        }
    }

    private HttpResponse<byte[]> post(String path, Object payload) throws Exception {
        byte[] body = ProtocolJson.bytes(payload);
        if (body.length > ProtocolV1.MAX_HTTP_BODY_BYTES) throw new IllegalArgumentException("Request exceeds bound");
        if (!IntegrationAuthentication.validToken(properties.getIntegrationToken())) throw new IllegalStateException("Credential unavailable");
        URI target = URI.create("http://" + monitor.getRawAuthority() + path);
        HttpRequest request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(3))
                .header("Authorization", "Bearer " + properties.getIntegrationToken())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        // Completion includes the body, and an outer deadline also bounds a server that stalls after headers.
        CompletableFuture<HttpResponse<byte[]>> pending = client.sendAsync(request, ignored -> new BoundedBody());
        try {
            return pending.get(4, TimeUnit.SECONDS);
        } finally {
            if (!pending.isDone()) pending.cancel(true);
        }
    }

    private RegistrationResponse readRegistration(byte[] body) {
        // Registration is a flat, six-field envelope. Strict grammar avoids parser-dependent boolean coercion.
        String json = new String(body, StandardCharsets.UTF_8).trim();
        if (json.length() > 2048 || !json.startsWith("{") || !json.endsWith("}")) {
            throw new IllegalArgumentException("Invalid registration response");
        }
        Matcher fields = REGISTRATION_FIELD.matcher(json.substring(1, json.length() - 1));
        Map<String, String> values = new HashMap<>();
        int position = 0;
        while (fields.find()) {
            if (fields.start() != position || values.put(fields.group(1), fields.group(2)) != null) {
                throw new IllegalArgumentException("Invalid registration response");
            }
            position = fields.end();
            if (position < json.length() - 2 && !fields.group(3).equals(",")) {
                throw new IllegalArgumentException("Invalid registration response");
            }
            if (position == json.length() - 2 && !fields.group(3).isEmpty()) {
                throw new IllegalArgumentException("Invalid registration response");
            }
        }
        if (position != json.length() - 2 || !values.keySet().equals(REGISTRATION_FIELDS)
                || !"1".equals(values.get("schemaVersion"))
                || !Set.of("true", "false").contains(values.get("accepted"))
                || !Set.of("true", "false").contains(values.get("configurationConflict"))
                || !values.get("statusCode").matches("\"[A-Z_]{1,64}\"")) {
            throw new IllegalArgumentException("Invalid registration response");
        }
        return new RegistrationResponse(1, UUID.fromString(unquoteUuid(values.get("applicationId"))),
                UUID.fromString(unquoteUuid(values.get("instanceId"))), Boolean.parseBoolean(values.get("accepted")),
                Boolean.parseBoolean(values.get("configurationConflict")),
                values.get("statusCode").substring(1, values.get("statusCode").length() - 1));
    }

    private static final Pattern REGISTRATION_FIELD = Pattern.compile(
            "\\G\\s*\"([A-Za-z]{1,32})\"\\s*:\\s*(\"[A-Za-z0-9_-]{1,64}\"|true|false|[0-9]{1,9})\\s*(,?)\\s*");
    private static final Set<String> REGISTRATION_FIELDS = Set.of("schemaVersion", "applicationId", "instanceId",
            "accepted", "configurationConflict", "statusCode");

    private String unquoteUuid(String value) {
        if (!value.matches("\"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\"")) {
            throw new IllegalArgumentException("Invalid registration identity");
        }
        return value.substring(1, value.length() - 1);
    }

    static URI validateUrl(String value, boolean advertised, List<String> allowedTargets) {
        try {
            if (value == null || value.length() > 2048) throw new IllegalArgumentException("Invalid integration endpoint");
            URI uri = URI.create(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean local = host.equals("localhost") || host.equals("127.0.0.1");
            boolean allowed = allowedTargets != null && allowedTargets.size() <= 32
                    && allowedTargets.contains(host + ":" + uri.getPort());
            String path = uri.getRawPath();
            boolean validPath = advertised ? "/log-context/v1".equals(path)
                    : path == null || path.isEmpty() || path.equals("/");
            if (!"http".equals(uri.getScheme()) || host.isEmpty() || !(local || allowed)
                    || uri.getPort() < 1 || uri.getPort() > 65535 || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || !validPath) {
                throw new IllegalArgumentException("Invalid integration endpoint");
            }
            return uri;
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid integration endpoint");
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > ProtocolV1.MAX_HTTP_BODY_BYTES - output.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IllegalArgumentException("Response exceeds bound"));
                    return;
                }
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                output.writeBytes(bytes);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable failure) {
            result.completeExceptionally(new IllegalStateException("Integration transport failed"));
        }
        @Override public void onComplete() { result.complete(output.toByteArray()); }
    }

    @Override public void close() {
        synchronized (closed) {
            if (closed.compareAndSet(false, true)) {
                executor.shutdownNow();
                client.shutdownNow();
            }
        }
    }
}
