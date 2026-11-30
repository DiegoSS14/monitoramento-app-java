package dev.logcontext.monitor.core.model;

import java.util.List;

/** Bounded result set and counts scoped to the selected application. */
public record IncidentPage(List<Incident> incidents, long filteredTotal, long applicationTotal,
                           int page, int size) {
    public IncidentPage {
        incidents = List.copyOf(incidents);
        if (filteredTotal < 0 || applicationTotal < filteredTotal || page < 0
                || size < 1 || size > IncidentQuery.MAX_SIZE || incidents.size() > size) {
            throw new IllegalArgumentException("Invalid incident page");
        }
    }
    public int pageCount() {
        return filteredTotal == 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, (filteredTotal + size - 1) / size);
    }
}
