package dev.logcontext.monitor.integration.application;

public enum IntegrationErrorCode {
    INVALID_AUTH,
    INVALID_REQUEST,
    INVALID_ENDPOINT,
    APPLICATION_LIMIT,
    ENABLED_LIMIT,
    IDENTITY_CONFLICT,
    INSTANCE_CONFLICT,
    INSTANCE_UNAVAILABLE,
    RATE_LIMITED
}
