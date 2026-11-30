package dev.logcontext.monitor.integration.application;

public final class IntegrationException extends RuntimeException {
    private final IntegrationErrorCode code;

    public IntegrationException(IntegrationErrorCode code) {
        super(code.name());
        this.code = code;
    }

    public IntegrationErrorCode code() { return code; }
}
