package org.openelisglobal.program.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;

/**
 * Imported program cases must start their analysis as NotStarted. If they
 * started as PendingReception (receptionApprovalRequired=true), sign-out would
 * skip the analysis and the result would never return to OpenMRS.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ProgramSampleImportInitialStatusTest {

    @Mock
    private IStatusService statusService;

    @InjectMocks
    private ProgramSampleImportServiceImpl service;

    @Test
    public void initialAnalysisStatus_isNotStarted() {
        when(statusService.getStatusID(AnalysisStatus.NotStarted)).thenReturn("4");
        when(statusService.getStatusID(AnalysisStatus.PendingReception)).thenReturn("99");

        assertEquals("4", service.initialAnalysisStatusId());
        verify(statusService, never()).getStatusID(AnalysisStatus.PendingReception);
    }

    @Test
    public void initialAnalysisStatus_neverUsesPendingReception() {
        when(statusService.getStatusID(any(AnalysisStatus.class))).thenReturn("4");

        service.initialAnalysisStatusId();

        verify(statusService).getStatusID(AnalysisStatus.NotStarted);
        verify(statusService, never()).getStatusID(AnalysisStatus.PendingReception);
    }
}
