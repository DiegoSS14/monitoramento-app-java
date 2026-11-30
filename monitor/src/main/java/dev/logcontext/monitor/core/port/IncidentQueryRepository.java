package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.IncidentPage;
import dev.logcontext.monitor.core.model.IncidentQuery;

/** Database-side bounded query; returned incidents contain sanitized samples only. */
public interface IncidentQueryRepository {
    IncidentPage search(IncidentQuery query);
}
