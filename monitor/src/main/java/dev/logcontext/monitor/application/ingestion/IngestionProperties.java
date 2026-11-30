package dev.logcontext.monitor.application.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@ConfigurationProperties(prefix = "monitor.ingestion")
public class IngestionProperties {
    @Min(250) @Max(10_000) private long pollIntervalMs = 1000;
    private int starterBatchSize = 25;
    @Pattern(regexp = "AVAILABLE") private String bootstrap = "AVAILABLE";
    private int maxActiveFiles = 100;
    private int maxFilesPerSource = 100;
    private int maxLineBytes = 16384;
    private int maxEventBytes = 262144;
    private int maxEventLines = 1000;
    private int maxEventsPerTick = 100;
    private int maxChunkBytes = 65536;
    private long idleFlushMs = 2000;
    private int retentionDays = 30;
    private int retentionIncidents = 10000;
    public void validate() {
        if (pollIntervalMs < 250 || pollIntervalMs > 10_000 || starterBatchSize < 1 || starterBatchSize > 100
                || !"AVAILABLE".equals(bootstrap) || maxActiveFiles < 1 || maxActiveFiles > 100
                || maxFilesPerSource < 1 || maxFilesPerSource > 100 || maxLineBytes < 256 || maxLineBytes > 16 * 1024
                || maxEventBytes < 1024 || maxEventBytes > 256 * 1024 || maxEventLines < 1 || maxEventLines > 1000
                || maxEventsPerTick < 1 || maxEventsPerTick > 100 || maxChunkBytes < 1024 || maxChunkBytes > 64 * 1024
                || idleFlushMs < 500 || idleFlushMs > 2_000 || retentionDays < 1 || retentionDays > 30
                || retentionIncidents < 100 || retentionIncidents > 10_000)
            throw new IllegalStateException("Invalid ingestion limits");
    }
    public long getPollIntervalMs() { return pollIntervalMs; } public void setPollIntervalMs(long v) { pollIntervalMs=v; }
    public int getStarterBatchSize() { return starterBatchSize; } public void setStarterBatchSize(int v) { starterBatchSize=v; }
    public String getBootstrap() { return bootstrap; } public void setBootstrap(String v) { bootstrap=v; }
    public int getMaxActiveFiles() { return maxActiveFiles; } public void setMaxActiveFiles(int v) { maxActiveFiles=v; }
    public int getMaxFilesPerSource() { return maxFilesPerSource; } public void setMaxFilesPerSource(int v) { maxFilesPerSource=v; }
    public int getMaxLineBytes() { return maxLineBytes; } public void setMaxLineBytes(int v) { maxLineBytes=v; }
    public int getMaxEventBytes() { return maxEventBytes; } public void setMaxEventBytes(int v) { maxEventBytes=v; }
    public int getMaxEventLines() { return maxEventLines; } public void setMaxEventLines(int v) { maxEventLines=v; }
    public int getMaxEventsPerTick() { return maxEventsPerTick; } public void setMaxEventsPerTick(int v) { maxEventsPerTick=v; }
    public int getMaxChunkBytes() { return maxChunkBytes; } public void setMaxChunkBytes(int v) { maxChunkBytes=v; }
    public long getIdleFlushMs() { return idleFlushMs; } public void setIdleFlushMs(long v) { idleFlushMs=v; }
    public int getRetentionDays() { return retentionDays; } public void setRetentionDays(int v) { retentionDays=v; }
    public int getRetentionIncidents() { return retentionIncidents; } public void setRetentionIncidents(int v) { retentionIncidents=v; }
}
