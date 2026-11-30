package dev.logcontext.protocol;

import java.util.Objects;
import java.util.UUID;

public record RegistrationResponse(int schemaVersion, UUID applicationId, UUID instanceId,
                                   boolean accepted, boolean configurationConflict,
                                   String statusCode) {
    public RegistrationResponse {
        Objects.requireNonNull(applicationId, "applicationId");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(statusCode, "statusCode");
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || statusCode.length() > 64) {
            throw new IllegalArgumentException("Registration response outside protocol limits");
        }
    }
}
