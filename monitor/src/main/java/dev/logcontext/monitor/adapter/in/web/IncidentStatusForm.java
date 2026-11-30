package dev.logcontext.monitor.adapter.in.web;

public class IncidentStatusForm {
    private String applicationId;
    private String expectedStatus;
    private String expectedOccurrenceCount;
    private String expectedLastSeen;
    private String status;
    private String statusFilter;
    private String severity;
    private String from;
    private String to;
    private String page = "0";
    private String size = "25";

    public String getApplicationId() { return applicationId; }
    public void setApplicationId(String applicationId) { this.applicationId = applicationId; }
    public String getExpectedStatus() { return expectedStatus; }
    public void setExpectedStatus(String expectedStatus) { this.expectedStatus = expectedStatus; }
    public String getExpectedOccurrenceCount() { return expectedOccurrenceCount; }
    public void setExpectedOccurrenceCount(String expectedOccurrenceCount) { this.expectedOccurrenceCount = expectedOccurrenceCount; }
    public String getExpectedLastSeen() { return expectedLastSeen; }
    public void setExpectedLastSeen(String expectedLastSeen) { this.expectedLastSeen = expectedLastSeen; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getStatusFilter() { return statusFilter; }
    public void setStatusFilter(String statusFilter) { this.statusFilter = statusFilter; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from; }
    public String getTo() { return to; }
    public void setTo(String to) { this.to = to; }
    public String getPage() { return page; }
    public void setPage(String page) { this.page = page; }
    public String getSize() { return size; }
    public void setSize(String size) { this.size = size; }
}
