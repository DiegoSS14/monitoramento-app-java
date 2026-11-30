package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.SourceType;

import java.util.ArrayList;
import java.util.List;

public class ApplicationForm {
    private String name;
    private String basePackage;
    private String parserId = "java-spring";
    private long version;
    private List<SourceForm> sources = new ArrayList<>(List.of(new SourceForm()));

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getBasePackage() { return basePackage; }
    public void setBasePackage(String basePackage) { this.basePackage = basePackage; }
    public String getParserId() { return parserId; }
    public void setParserId(String parserId) { this.parserId = parserId; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public List<SourceForm> getSources() { return sources; }
    public void setSources(List<SourceForm> sources) { this.sources = sources == null ? new ArrayList<>() : sources; }

    public static class SourceForm {
        private SourceType type;
        private String rootId;
        private String relativePath;
        private InitialPosition initialPosition = InitialPosition.END;
        private boolean initialPositionExplicit;

        public SourceType getType() { return type; }
        public void setType(SourceType type) { this.type = type; }
        public String getRootId() { return rootId; }
        public void setRootId(String rootId) { this.rootId = rootId; }
        public String getRelativePath() { return relativePath; }
        public void setRelativePath(String relativePath) { this.relativePath = relativePath; }
        public InitialPosition getInitialPosition() { return initialPosition; }
        public void setInitialPosition(InitialPosition initialPosition) { this.initialPosition = initialPosition; }
        public boolean isInitialPositionExplicit() { return initialPositionExplicit; }
        public void setInitialPositionExplicit(boolean initialPositionExplicit) {
            this.initialPositionExplicit = initialPositionExplicit;
        }
    }
}
