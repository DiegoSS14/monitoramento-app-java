package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.ApplicationChoice;
import dev.logcontext.monitor.application.incident.IncidentDashboardException;
import dev.logcontext.monitor.application.incident.IncidentDashboardService;
import dev.logcontext.monitor.application.incident.IncidentStatusUpdateService;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.IncidentQuery;
import dev.logcontext.monitor.core.model.IncidentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

class IncidentDashboardControllerTest {
    private final IncidentDashboardService dashboard = mock(IncidentDashboardService.class);
    private final IncidentStatusUpdateService statuses = mock(IncidentStatusUpdateService.class);
    private MockMvc mvc;
    private final UUID applicationId = UUID.randomUUID();

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new IncidentDashboardController(dashboard, statuses))
                .setControllerAdvice(new IncidentDashboardExceptionHandler()).build();
        when(dashboard.applications()).thenReturn(List.of(new ApplicationChoice(applicationId, "sample", EventOrigin.FILES, true)));
    }

    @Test void initialDashboardDoesNotQueryWithoutSelectedApplication() throws Exception {
        mvc.perform(get("/incidents")).andExpect(status().isOk());
        verify(dashboard, never()).search(any());
        verify(dashboard, never()).sourceSummary(any(), any());
    }

    @Test void workspaceValidatesIncidentSelectionAndOwnership() throws Exception {
        UUID incidentId = UUID.randomUUID();
        mvc.perform(get("/incidents").param("incidentId", incidentId.toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/incidents").param("incidentId", "invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString())
                        .param("incidentId", incidentId.toString()))
                .andExpect(status().isOk());
        verify(dashboard).detail(incidentId, applicationId);
        when(dashboard.detail(incidentId, applicationId)).thenThrow(
                new IncidentDashboardException(IncidentDashboardException.Code.NOT_FOUND));
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString())
                        .param("incidentId", incidentId.toString()))
                .andExpect(status().isNotFound());
    }

    @Test void statusReturnsToWorkspaceAndKeepsSelectedIncident() throws Exception {
        UUID incidentId = UUID.randomUUID();
        mvc.perform(post("/incidents/{id}/status", incidentId)
                        .param("applicationId", applicationId.toString()).param("workspace", "true")
                        .param("expectedStatus", "OPEN").param("status", "RESOLVED")
                        .param("expectedOccurrenceCount", "1").param("expectedLastSeen", "2026-02-02T12:30:00Z"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/incidents?page=0&size=25&applicationId=" + applicationId
                        + "&incidentId=" + incidentId + "#incident-inspection"));
    }

    @Test void queryRejectsInvalidDateRangeSizeAndEnum() throws Exception {
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString()).param("from", "2026-02-30"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString()).param("size", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString()).param("severity", "TRACE\nERROR"))
                .andExpect(status().isBadRequest());
        verify(dashboard, never()).search(any());
    }

    @Test void unknownApplicationIsNotFoundAndBadPageRejected() throws Exception {
        mvc.perform(get("/incidents").param("applicationId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString()).param("page", "-1"))
                .andExpect(status().isBadRequest());
    }

    @Test void datesAreStrictUtcDayBoundariesAndDefaultPageIsBounded() throws Exception {
        mvc.perform(get("/incidents").param("applicationId", applicationId.toString())
                        .param("from", "2026-02-01").param("to", "2026-02-02"))
                .andExpect(status().isOk());
        ArgumentCaptor<IncidentQuery> query = ArgumentCaptor.forClass(IncidentQuery.class);
        verify(dashboard).search(query.capture());
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), query.getValue().fromInclusive());
        assertEquals(Instant.parse("2026-02-03T00:00:00Z"), query.getValue().toExclusive());
        assertEquals(0, query.getValue().page());
        assertEquals(25, query.getValue().size());
    }

    @Test void statusPostUsesExpectedStateAndPreservesQueryOnPrg() throws Exception {
        UUID incidentId = UUID.randomUUID();
        mvc.perform(post("/incidents/{id}/status", incidentId)
                        .param("applicationId", applicationId.toString())
                        .param("expectedStatus", "OPEN").param("status", "IN_PROGRESS")
                        .param("expectedOccurrenceCount", "3").param("expectedLastSeen", "2026-02-02T12:30:00Z")
                        .param("severity", "ERROR").param("statusFilter", "OPEN")
                        .param("from", "2026-02-01").param("to", "2026-02-02")
                        .param("page", "2").param("size", "50"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/incidents/" + incidentId
                        + "?severity=ERROR&status=OPEN&from=2026-02-01&to=2026-02-02&page=2&size=50&applicationId="
                        + applicationId));
        verify(statuses).update(incidentId, applicationId, IncidentStatus.OPEN, 3,
                Instant.parse("2026-02-02T12:30:00Z"), IncidentStatus.IN_PROGRESS);
    }

    @Test void statusConflictUsesPrgAndSafeFlashMessage() throws Exception {
        UUID incidentId = UUID.randomUUID();
        doThrow(new IncidentDashboardException(IncidentDashboardException.Code.STATUS_CONFLICT))
                .when(statuses).update(incidentId, applicationId, IncidentStatus.OPEN, 1,
                        Instant.parse("2026-02-02T12:30:00Z"), IncidentStatus.RESOLVED);

        mvc.perform(post("/incidents/{id}/status", incidentId)
                        .param("applicationId", applicationId.toString())
                        .param("expectedStatus", "OPEN").param("status", "RESOLVED")
                        .param("expectedOccurrenceCount", "1").param("expectedLastSeen", "2026-02-02T12:30:00Z"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("statusConflictMessage",
                        "O incidente foi alterado em outra operação. Recarregue e tente novamente."));

        verify(statuses).update(incidentId, applicationId, IncidentStatus.OPEN, 1,
                Instant.parse("2026-02-02T12:30:00Z"), IncidentStatus.RESOLVED);
    }

    @Test void statusPostRejectsNonStrictOccurrenceSnapshotAndInvalidInstant() throws Exception {
        UUID incidentId = UUID.randomUUID();
        mvc.perform(post("/incidents/{id}/status", incidentId)
                        .param("applicationId", applicationId.toString()).param("expectedStatus", "OPEN")
                        .param("status", "RESOLVED").param("expectedOccurrenceCount", "+1")
                        .param("expectedLastSeen", "2026-02-02T12:30:00Z"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/incidents/{id}/status", incidentId)
                        .param("applicationId", applicationId.toString()).param("expectedStatus", "OPEN")
                        .param("status", "RESOLVED").param("expectedOccurrenceCount", "1")
                        .param("expectedLastSeen", "2026-02-30T12:30:00Z"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(statuses);
    }

    @Test void statusPostRejectsMissingOccurrenceSnapshotFields() throws Exception {
        mvc.perform(post("/incidents/{id}/status", UUID.randomUUID())
                        .param("applicationId", applicationId.toString())
                        .param("expectedStatus", "OPEN").param("status", "RESOLVED"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(statuses);
    }
}
