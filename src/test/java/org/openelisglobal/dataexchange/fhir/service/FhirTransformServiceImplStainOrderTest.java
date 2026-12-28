package org.openelisglobal.dataexchange.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.program.service.stain.ProgramStainOrderService;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder.Status;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Special stains ordered from a pathology case get their own OpenMRS order. At
 * sign-out that order must be completed too, or it stays "In progress" in
 * OpenMRS for ever.
 */
public class FhirTransformServiceImplStainOrderTest {

    private static final String SAMPLE_ID = "42";
    private static final String LAB_NO = "DEV0126000000000042";

    private FhirTransformServiceImpl service;
    private ProgramStainOrderService stainOrderService;
    private FhirPersistanceService fhirPersistanceService;
    private Sample sample;

    @Before
    public void setUp() {
        service = new FhirTransformServiceImpl();
        stainOrderService = mock(ProgramStainOrderService.class);
        fhirPersistanceService = mock(FhirPersistanceService.class);
        FhirConfig fhirConfig = mock(FhirConfig.class);
        when(fhirConfig.getOeFhirSystem()).thenReturn("http://openelis-global.org");
        ReflectionTestUtils.setField(service, "stainOrderService", stainOrderService);
        ReflectionTestUtils.setField(service, "fhirPersistanceService", fhirPersistanceService);
        ReflectionTestUtils.setField(service, "fhirConfig", fhirConfig);
        sample = mock(Sample.class);
        when(sample.getId()).thenReturn(SAMPLE_ID);
        when(sample.getAccessionNumber()).thenReturn(LAB_NO);
    }

    private ProgramStainOrder stain(String uuid, Status status) {
        ProgramStainOrder order = new ProgramStainOrder();
        order.setOrderUuid(uuid);
        order.setStatus(status);
        return order;
    }

    private Task acceptedTask(String uuid) {
        Task task = new Task();
        task.setId("task-" + uuid);
        task.setStatus(TaskStatus.ACCEPTED);
        when(fhirPersistanceService.getTaskBasedOnServiceRequest(uuid)).thenReturn(Optional.of(task));
        return task;
    }

    private ServiceRequest serviceRequest(String uuid) {
        ServiceRequest serviceRequest = new ServiceRequest();
        serviceRequest.setId(uuid);
        when(fhirPersistanceService.getServiceRequestByReferingId(uuid)).thenReturn(Optional.of(serviceRequest));
        return serviceRequest;
    }

    @Test
    public void completesTheTask_andGivesTheOrderTheLabNumber_forAStainSentToOpenMrs() {
        when(stainOrderService.getBySampleId(SAMPLE_ID)).thenReturn(List.of(stain("sr-pas", Status.SENT)));
        Task task = acceptedTask("sr-pas");
        ServiceRequest serviceRequest = serviceRequest("sr-pas");

        List<Resource> resources = service.completedStainOrderResources(sample);

        assertEquals(TaskStatus.COMPLETED, task.getStatus());
        assertEquals(LAB_NO, serviceRequest.getRequisition().getValue());
        assertEquals(List.of(task, serviceRequest), resources);
    }

    @Test
    public void leavesOutStainsThatAreNotActiveInOpenMrs() {
        when(stainOrderService.getBySampleId(SAMPLE_ID)).thenReturn(List.of(stain("sr-cancelled", Status.CANCELLED),
                stain("sr-failed", Status.FAILED), stain("sr-pending", Status.PENDING)));

        assertTrue(service.completedStainOrderResources(sample).isEmpty());
        verify(fhirPersistanceService, never()).getTaskBasedOnServiceRequest(anyString());
    }

    @Test
    public void skipsAStainWhoseTaskHasNotSyncedYet() {
        when(stainOrderService.getBySampleId(SAMPLE_ID))
                .thenReturn(List.of(stain("sr-new", Status.SENT), stain("sr-pas", Status.SENT)));
        when(fhirPersistanceService.getTaskBasedOnServiceRequest("sr-new")).thenReturn(Optional.empty());
        Task task = acceptedTask("sr-pas");
        ServiceRequest serviceRequest = serviceRequest("sr-pas");

        assertEquals(List.of(task, serviceRequest), service.completedStainOrderResources(sample));
    }

    @Test
    public void keepsAnExistingLabNumber() {
        when(stainOrderService.getBySampleId(SAMPLE_ID)).thenReturn(List.of(stain("sr-pas", Status.SENT)));
        acceptedTask("sr-pas");
        ServiceRequest serviceRequest = serviceRequest("sr-pas");
        serviceRequest.getRequisition().setValue("EARLIER");

        service.completedStainOrderResources(sample);

        assertEquals("EARLIER", serviceRequest.getRequisition().getValue());
    }
}
