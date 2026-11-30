package dev.logcontext.monitor.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "monitor")
public class MonitorProperties {

    @NotNull
    @Valid
    private List<AllowedRoot> allowedRoots = new ArrayList<>();

    public List<AllowedRoot> getAllowedRoots() {
        return allowedRoots;
    }

    public void setAllowedRoots(List<AllowedRoot> allowedRoots) {
        this.allowedRoots = allowedRoots;
    }

    public static class AllowedRoot {

        @NotBlank
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
        private String id;

        @NotBlank
        private String path;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }
    }
}
