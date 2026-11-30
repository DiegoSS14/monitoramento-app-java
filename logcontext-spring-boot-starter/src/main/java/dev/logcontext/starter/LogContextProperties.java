package dev.logcontext.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.util.List;

@ConfigurationProperties(prefix = "logcontext", ignoreInvalidFields = true)
public class LogContextProperties {
    private boolean enabled;
    private String monitorUrl = "http://127.0.0.1:8080";
    private String applicationId;
    private String basePackage;
    private String integrationToken;
    private String advertisedBaseUrl;
    private int eventBufferSize = 1000;
    private long eventBufferBytes = 8L * 1024 * 1024;
    private List<String> allowedMonitorTargets = List.of();
    private String minimumLevel = "WARN";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getMonitorUrl() { return monitorUrl; }
    public void setMonitorUrl(String monitorUrl) { this.monitorUrl = monitorUrl; }
    public String getApplicationId() { return applicationId; }
    public void setApplicationId(String applicationId) { this.applicationId = applicationId; }
    public String getBasePackage() { return basePackage; }
    public void setBasePackage(String basePackage) { this.basePackage = basePackage; }
    public String getIntegrationToken() { return integrationToken; }
    public void setIntegrationToken(String integrationToken) { this.integrationToken = integrationToken; }
    public String getAdvertisedBaseUrl() { return advertisedBaseUrl; }
    public void setAdvertisedBaseUrl(String advertisedBaseUrl) { this.advertisedBaseUrl = advertisedBaseUrl; }
    public int getEventBufferSize() { return eventBufferSize; }
    public void setEventBufferSize(int eventBufferSize) { this.eventBufferSize = eventBufferSize; }
    public long getEventBufferBytes() { return eventBufferBytes; }
    public void setEventBufferBytes(long eventBufferBytes) { this.eventBufferBytes = eventBufferBytes; }
    public List<String> getAllowedMonitorTargets() { return allowedMonitorTargets; }
    public void setAllowedMonitorTargets(List<String> targets) { this.allowedMonitorTargets = targets; }
    public String getMinimumLevel() { return minimumLevel; }
    public void setMinimumLevel(String level) { this.minimumLevel = level; }
}
