package dev.logcontext.monitor.integration.application;

import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.protocol.HeartbeatRequest;
import dev.logcontext.protocol.RegistrationRequest;
import dev.logcontext.protocol.RegistrationResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DefaultIntegrationService implements IntegrationUseCases {
    private final IntegrationApplicationRepository repository;
    private final IntegrationProperties properties;
    private final Clock clock;
    private final Instant monitorStartedAt;
    private long windowSecond;
    private int receivedInWindow;

    public DefaultIntegrationService(IntegrationApplicationRepository repository,
                                     IntegrationProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
        this.monitorStartedAt = clock.instant();
    }

    @Override
    public synchronized RegistrationResponse register(RegistrationRequest request, String authorization) {
        authorize(authorization);
        rateLimit();
        validateAddress(request.advertisedBaseUrl());
        Instant receivedAt = clock.instant();
        IntegratedApplication application = repository.register(request, receivedAt, monitorStartedAt);
        boolean conflict = application.basePackage() == null || application.basePackage().isBlank();
        return new RegistrationResponse(1, application.id(), request.instanceId(), !conflict, conflict,
                conflict ? "CONFIGURATION_REQUIRED" : "REGISTERED");
    }

    @Override
    public void heartbeat(HeartbeatRequest request, String authorization) {
        authorize(authorization);
        rateLimit();
        validateAddress(request.advertisedBaseUrl());
        repository.heartbeat(request.applicationKey(), request.instanceId(), request.bootTime(),
                request.advertisedBaseUrl(), request.protocolVersion(), clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public List<IntegratedApplication> listApplications() {
        return repository.findAll(monitorStartedAt);
    }

    @Override
    @Transactional(readOnly = true)
    public IntegratedApplication ingestionTarget(UUID applicationId, UUID instanceId) {
        IntegratedApplication app = repository.findById(applicationId, monitorStartedAt)
                .orElseThrow(() -> new IntegrationException(IntegrationErrorCode.IDENTITY_CONFLICT));
        var instance = app.instances().stream().filter(candidate -> candidate.instanceId().equals(instanceId)).findFirst().orElse(null);
        boolean fresh = instance != null && instance.connected();
        if (!app.enabled() || !fresh || app.basePackage() == null)
            throw new IntegrationException(IntegrationErrorCode.INSTANCE_UNAVAILABLE);
        return app;
    }

    private void authorize(String authorization) {
        String token = properties.getToken();
        if (token == null || token.length() < 32 || token.length() > 512 || authorization == null
                || !authorization.startsWith("Bearer ")
                || !java.security.MessageDigest.isEqual(token.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                authorization.substring(7).getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_AUTH);
        }
    }

    private synchronized void rateLimit() {
        long second = clock.instant().getEpochSecond();
        if (second != windowSecond) { windowSecond = second; receivedInWindow = 0; }
        if (++receivedInWindow > 50) throw new IntegrationException(IntegrationErrorCode.RATE_LIMITED);
    }

    private void validateAddress(String value) {
        try {
            java.net.URI uri = new java.net.URI(value);
            if (!"http".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getPort() < 1
                    || uri.getPort() > 65535 || uri.getRawPath() == null
                || !uri.getRawPath().equals("/log-context/v1") || uri.getHost() == null
                    || !properties.isAllowed(uri.getHost(), uri.getPort())) {
                throw new IntegrationException(IntegrationErrorCode.INVALID_ENDPOINT);
            }
        } catch (java.net.URISyntaxException exception) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_ENDPOINT);
        }
    }
}
