package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.incident.IncidentDashboardException;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.ApplicationChoice;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.SourceSummary;
import dev.logcontext.monitor.application.incident.IncidentDashboardService;
import dev.logcontext.monitor.application.incident.IncidentDashboardService.SafeIncidentDetail;
import dev.logcontext.monitor.application.incident.IncidentStatusUpdateService;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.IncidentPage;
import dev.logcontext.monitor.core.model.IncidentQuery;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/incidents")
public class IncidentDashboardController {
    private static final DateTimeFormatter STRICT_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
            .withResolverStyle(ResolverStyle.STRICT);
    private final IncidentDashboardService dashboard;
    private final IncidentStatusUpdateService statuses;

    public IncidentDashboardController(IncidentDashboardService dashboard, IncidentStatusUpdateService statuses) {
        this.dashboard = dashboard;
        this.statuses = statuses;
    }

    @InitBinder({"query", "statusForm"})
    void allowedFields(WebDataBinder binder) {
        binder.setAllowedFields("applicationId", "severity", "status", "from", "to", "page", "size",
                "expectedStatus", "expectedOccurrenceCount", "expectedLastSeen", "statusFilter");
    }

    @ModelAttribute
    void initializeCsrf(HttpServletRequest request) {
        Object token = request.getAttribute(CsrfToken.class.getName());
        if (token instanceof CsrfToken csrf) csrf.getToken();
    }

    @GetMapping
    public String list(@RequestParam(required = false) String applicationId,
                       @RequestParam(required = false) String severity,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String from,
                       @RequestParam(required = false) String to,
                       @RequestParam(required = false) String page,
                        @RequestParam(required = false) String size,
                        @RequestParam(required = false) String incidentId,
                        Model model) {
        IncidentQueryForm form = new IncidentQueryForm(applicationId, severity, status, from, to,
                page == null ? "0" : page, size == null ? "25" : size);
        String view = render(form, model, "incidents/list");
        UUID selectedIncident = parseUuid(incidentId);
        if (selectedIncident != null) {
            UUID selectedApplication = parseUuid(applicationId);
            if (selectedApplication == null) throw badRequest();
            model.addAttribute("incident", dashboard.detail(selectedIncident, selectedApplication));
        }
        model.addAttribute("selectedIncidentId", selectedIncident);
        model.addAttribute("integratedDetail", true);
        return view;
    }

    @GetMapping("/fragment")
    public String fragment(@RequestParam(required = false) String applicationId,
                           @RequestParam(required = false) String severity,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) String from,
                           @RequestParam(required = false) String to,
                           @RequestParam(required = false) String page,
                            @RequestParam(required = false) String size,
                            @RequestParam(required = false) String incidentId,
                            Model model) {
        IncidentQueryForm form = new IncidentQueryForm(applicationId, severity, status, from, to,
                page == null ? "0" : page, size == null ? "25" : size);
        render(form, model, "incidents/fragment");
        model.addAttribute("selectedIncidentId", parseUuid(incidentId));
        return "incidents/fragment";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, @RequestParam(required = false) String applicationId, Model model) {
        UUID selected = parseUuid(applicationId);
        SafeIncidentDetail incident = dashboard.detail(id, selected);
        model.addAttribute("incident", incident);
        model.addAttribute("applicationName", incident.applicationName());
        model.addAttribute("selectedApplicationId", selected == null ? incident.applicationId() : selected);
        model.addAttribute("pageTitle", "Detalhe do incidente");
        model.addAttribute("integratedDetail", false);
        return "incidents/detail";
    }

    @PostMapping("/{id}/status")
    public String updateStatus(@PathVariable UUID id, @ModelAttribute("statusForm") IncidentStatusForm form,
                                @RequestParam(defaultValue = "false") boolean workspace,
                                RedirectAttributes redirect) {
        UUID applicationId = parseUuid(form.getApplicationId());
        if (applicationId == null) throw badRequest();
        IncidentStatus expected = parseStatus(form.getExpectedStatus());
        IncidentStatus replacement = parseStatus(form.getStatus());
        long expectedOccurrenceCount = parseExpectedOccurrenceCount(form.getExpectedOccurrenceCount());
        Instant expectedLastSeen = parseExpectedLastSeen(form.getExpectedLastSeen());
        try {
            statuses.update(id, applicationId, expected, expectedOccurrenceCount, expectedLastSeen, replacement);
        } catch (IncidentDashboardException conflict) {
            if (conflict.code() != IncidentDashboardException.Code.STATUS_CONFLICT) throw conflict;
            redirect.addFlashAttribute("statusConflictMessage",
                    "O incidente foi alterado em outra operação. Recarregue e tente novamente.");
        }
        addPreservedQuery(redirect, form);
        redirect.addAttribute("applicationId", applicationId);
        if (workspace) {
            redirect.addAttribute("incidentId", id);
            return "redirect:/incidents#incident-inspection";
        }
        redirect.addAttribute("id", id);
        return "redirect:/incidents/{id}";
    }

    private String render(IncidentQueryForm form, Model model, String view) {
        List<ApplicationChoice> applications = dashboard.applications();
        UUID selected = parseUuid(form.getApplicationId());
        IncidentPage page;
        SourceSummary sourceSummary = SourceSummary.empty();
        if (selected == null) {
            int requestedPage = parseInteger(form.getPage(), 0, Integer.MAX_VALUE);
            int requestedSize = parseInteger(form.getSize(), 1, IncidentQuery.MAX_SIZE);
            parseEnum(form.getSeverity(), LogSeverity.class);
            parseStatus(form.getStatus());
            Instant from = parseDate(form.getFrom(), false);
            Instant to = parseDate(form.getTo(), true);
            if (from != null && to != null && !from.isBefore(to)) throw badRequest();
            page = new IncidentPage(List.of(), 0, 0, requestedPage, requestedSize);
        } else {
            ApplicationChoice choice = applications.stream().filter(application -> application.id().equals(selected))
                    .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            IncidentQuery query = parseQuery(form, selected);
            page = dashboard.search(query);
            sourceSummary = dashboard.sourceSummary(selected, choice.origin());
        }
        model.addAttribute("applications", applications);
        model.addAttribute("selectedApplicationId", selected);
        model.addAttribute("query", form);
        model.addAttribute("page", page);
        model.addAttribute("sourceSummary", sourceSummary);
        model.addAttribute("pageTitle", "Incidentes");
        return view;
    }

    private IncidentQuery parseQuery(IncidentQueryForm form, UUID applicationId) {
        int page = parseInteger(form.getPage(), 0, Integer.MAX_VALUE);
        int size = parseInteger(form.getSize(), 1, IncidentQuery.MAX_SIZE);
        LogSeverity severity = parseEnum(form.getSeverity(), LogSeverity.class);
        IncidentStatus status = parseStatus(form.getStatus());
        Instant from = parseDate(form.getFrom(), false);
        Instant to = parseDate(form.getTo(), true);
        if (from != null && to != null && !from.isBefore(to)) throw badRequest();
        try { return new IncidentQuery(applicationId, severity, status, from, to, page, size); }
        catch (IllegalArgumentException invalid) { throw badRequest(); }
    }

    private Instant parseDate(String value, boolean exclusiveEnd) {
        if (value == null || value.isEmpty()) return null;
        try {
            LocalDate date = LocalDate.parse(value, STRICT_DATE);
            return (exclusiveEnd ? date.plusDays(1) : date).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (RuntimeException invalid) { throw badRequest(); }
    }

    private static int parseInteger(String value, int minimum, int maximum) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum || parsed > maximum) throw badRequest();
            return parsed;
        } catch (NumberFormatException invalid) { throw badRequest(); }
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isEmpty()) return null;
        if (!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw badRequest();
        }
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { throw badRequest(); }
    }

    private static IncidentStatus parseStatus(String value) {
        return parseEnum(value, IncidentStatus.class);
    }

    private static long parseExpectedOccurrenceCount(String value) {
        if (value == null || !value.matches("[1-9][0-9]*")) throw badRequest();
        try { return Long.parseLong(value); }
        catch (NumberFormatException invalid) { throw badRequest(); }
    }

    private static Instant parseExpectedLastSeen(String value) {
        if (value == null || value.isEmpty()) throw badRequest();
        try { return Instant.parse(value); }
        catch (RuntimeException invalid) { throw badRequest(); }
    }

    private static <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        if (value == null || value.isEmpty()) return null;
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException invalid) { throw badRequest(); }
    }

    private static boolean present(String value) { return value != null && !value.isEmpty(); }

    private static void addPreservedQuery(RedirectAttributes redirect, IncidentStatusForm form) {
        addIfPresent(redirect, "severity", form.getSeverity());
        addIfPresent(redirect, "status", form.getStatusFilter());
        addIfPresent(redirect, "from", form.getFrom());
        addIfPresent(redirect, "to", form.getTo());
        addIfPresent(redirect, "page", form.getPage());
        addIfPresent(redirect, "size", form.getSize());
    }

    private static void addIfPresent(RedirectAttributes redirect, String key, String value) {
        if (present(value)) redirect.addAttribute(key, value);
    }

    private static ResponseStatusException badRequest() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    public static class IncidentQueryForm {
        private String applicationId;
        private String severity;
        private String status;
        private String from;
        private String to;
        private String page = "0";
        private String size = "25";

        public IncidentQueryForm() { }
        IncidentQueryForm(String applicationId, String severity, String status,
                          String from, String to, String page, String size) {
            this.applicationId = applicationId;
            this.severity = severity;
            this.status = status;
            this.from = from;
            this.to = to;
            this.page = page;
            this.size = size;
        }
        public String getApplicationId() { return applicationId; }
        public void setApplicationId(String applicationId) { this.applicationId = applicationId; }
        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getFrom() { return from; }
        public void setFrom(String from) { this.from = from; }
        public String getTo() { return to; }
        public void setTo(String to) { this.to = to; }
        public String getPage() { return page; }
        public void setPage(String page) { this.page = page; }
        public String getSize() { return size; }
        public void setSize(String size) { this.size = size; }
    }
}
