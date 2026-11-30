package dev.logcontext.monitor.integration.application;

import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.protocol.HeartbeatRequest;
import dev.logcontext.protocol.RegistrationRequest;
import dev.logcontext.protocol.RegistrationResponse;

import java.util.List;

public interface IntegrationUseCases {
    RegistrationResponse register(RegistrationRequest request, String authorization);
    void heartbeat(HeartbeatRequest request, String authorization);
    List<IntegratedApplication> listApplications();
    IntegratedApplication ingestionTarget(java.util.UUID applicationId, java.util.UUID instanceId);
}
