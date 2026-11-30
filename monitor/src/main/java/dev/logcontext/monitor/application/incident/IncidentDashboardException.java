package dev.logcontext.monitor.application.incident;

public final class IncidentDashboardException extends RuntimeException {
    public enum Code { INVALID_QUERY, NOT_FOUND, STATUS_CONFLICT }
    private final Code code;

    public IncidentDashboardException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() { return code; }
}
