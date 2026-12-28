package org.openelisglobal.dataexchange.fhir.service;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.MethodOutcome;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.IQuery;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.validator.GenericValidator;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IDomainResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Condition;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.ServiceRequest.ServiceRequestStatus;
import org.hl7.fhir.r4.model.Specimen;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.exception.FhirLocalPersistingException;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;
import org.openelisglobal.dataexchange.fhir.service.TaskWorker.TaskResult;
import org.openelisglobal.dataexchange.order.action.DBOrderExistanceChecker;
import org.openelisglobal.dataexchange.order.action.IOrderInterpreter.InterpreterResults;
import org.openelisglobal.dataexchange.order.action.IOrderPersister;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.program.service.ProgramSampleImportService;
import org.openelisglobal.program.service.ProgramService;
import org.openelisglobal.program.service.stain.SpecialStainOrderService;
import org.openelisglobal.program.valueholder.Program;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.valueholder.Provider;
import org.openelisglobal.referral.fhir.service.FhirReferralService;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.valueholder.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class FhirApiWorkFlowServiceImpl implements FhirApiWorkflowService {

    @Autowired
    private SpecialStainOrderService specialStainOrderService;
    @Autowired
    private FhirContext fhirContext;
    @Autowired
    private FhirConfig fhirConfig;
    @Autowired
    private FhirUtil fhirUtil;
    @Autowired
    private FhirPersistanceService fhirPersistanceService;
    @Autowired
    private FhirReferralService fhirReferralService;
    @Autowired
    private ReferralService referralService;
    @Autowired
    private FhirTransformService fhirTransformService;
    @Autowired
    private OrganizationService organizationService;
    @Autowired
    private ProviderService providerService;
    @Autowired
    private ProgramService programService;
    @Autowired
    private ProgramSampleImportService programSampleImportService;

    @Value("${org.openelisglobal.fhirstore.uri}")
    private String localFhirStorePath;

    @Value("${org.openelisglobal.remote.source.updateStatus}")
    private Optional<Boolean> remoteStoreUpdateStatus;

    @Override
    @Scheduled(initialDelay = 10 * 1000, fixedRateString = "${org.openelisglobal.remote.poll.frequency:120000}")
    public void pollForRemoteTasks() {
        processWorkflow(ResourceType.Task);
    }

    @Override
    @Async
    public void processWorkflow(ResourceType resourceType) {
        for (String remoteStorePath : fhirConfig.getRemoteStorePaths()) {
            switch (resourceType) {
            case Task:
                try {
                    beginTaskImportOrderPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task import workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
                try {
                    beginTaskCheckIfAcceptedPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task accepted workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                } catch (FhirLocalPersistingException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task result import workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
                try {
                    beginTaskImportResultsPath(remoteStorePath);
                } catch (RuntimeException e) {
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow",
                            "could not process Task workflow using remote address: " + remoteStorePath);
                    LogEvent.logError(this.getClass().getSimpleName(), "processWorkflow", e.getMessage());
                }
            default:
            }
        }
    }

    private void beginTaskCheckIfAcceptedPath(String remoteStorePath) throws FhirLocalPersistingException {
        if (fhirConfig.getRemoteStoreIdentifier().isEmpty()) {
            return;
        }

        Map<String, Resource> updateResources = new HashMap<>();

        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        for (UUID referralTaskUuid : referralService.getSentReferralUuids()) {
            try {
                IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                        .forResource(Task.class) //
                        .returnBundle(Bundle.class) //
                        .include(Task.INCLUDE_BASED_ON) // serviceRequest
                        .where(Task.STATUS.exactly().codes(TaskStatus.REQUESTED.toCode(), TaskStatus.RECEIVED.toCode())) //
                        .where(Task.RES_ID.exactly().identifier(referralTaskUuid.toString()));
                Bundle originalTasksBundle = searchQuery.execute();
                if (originalTasksBundle.hasEntry()) {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskCheckIfAcceptedPath",
                            "received bundle with " + originalTasksBundle.getEntry().size() + " entries");
                } else {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskCheckIfAcceptedPath",
                            "received bundle with 0 entries");
                }
                Map<String, Task> originalTasksById = new HashMap<>();
                for (BundleEntryComponent bundleEntry : originalTasksBundle.getEntry()) {
                    if (bundleEntry.hasResource()
                            && bundleEntry.getResource().getResourceType().equals(ResourceType.Task)) {
                        Task originalTask = (Task) bundleEntry.getResource();
                        originalTasksById.put(originalTask.getIdElement().getIdPart(), originalTask);
                    }
                }
                if (originalTasksById.size() <= 0) {
                    return;
                }

                List<Task> receivedTasks = new ArrayList<>();
                List<Task> acceptedTasks = new ArrayList<>();
                List<Task> rejectedTasks = new ArrayList<>();
                for (Entry<String, Task> taskEntry : originalTasksById.entrySet()) {
                    Optional<Task> task = fhirPersistanceService.getTaskBasedOnTask(taskEntry.getKey());
                    if (task.isPresent()) {
                        LogEvent.logTrace(FhirApiWorkFlowServiceImpl.class.getName(), "beginTaskCheckIfAcceptedPath",
                                "task " + task.get().getIdElement().getIdPart() + " has been detected as "
                                        + task.get().getStatus());
                        LogEvent.logTrace(FhirApiWorkFlowServiceImpl.class.getName(), "beginTaskCheckIfAcceptedPath",
                                "changing task " + taskEntry.getKey() + " to " + task.get().getStatus());
                        if (TaskStatus.RECEIVED.equals(task.get().getStatus())) {
                            Task taskBasedOnOrginalTask = task.get();
                            Task originalTask = taskEntry.getValue();
                            originalTask.setStatus(TaskStatus.RECEIVED);
                            updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                            receivedTasks.add(originalTasksById.get(
                                    taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                        }
                        if (TaskStatus.ACCEPTED.equals(task.get().getStatus())) {
                            Task taskBasedOnOrginalTask = task.get();
                            Task originalTask = taskEntry.getValue();
                            originalTask.setStatus(TaskStatus.ACCEPTED);
                            updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                            acceptedTasks.add(originalTasksById.get(
                                    taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                        }
                        if (TaskStatus.REJECTED.equals(task.get().getStatus())) {
                            Task taskBasedOnOrginalTask = task.get();
                            Task originalTask = taskEntry.getValue();
                            originalTask.setStatus(TaskStatus.REJECTED);
                            updateResources.put(originalTask.getIdElement().getIdPart(), originalTask);
                            rejectedTasks.add(originalTasksById.get(
                                    taskBasedOnOrginalTask.getBasedOnFirstRep().getReferenceElement().getIdPart()));
                        }
                    }
                }
            } catch (RuntimeException e) {
                LogEvent.logError("could not check/update state of referral with UUID: " + referralTaskUuid, e);
            }
        }

        fhirPersistanceService.updateFhirResourcesInFhirStore(updateResources);
    }

    private void beginTaskImportResultsPath(String remoteStorePath) {
        if (fhirConfig.getRemoteStoreIdentifier().isEmpty()) {
            return;
        }

        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        // IQuery<Bundle> searchQuery = sourceFhirClient.search()//
        // .forResource(Task.class)//
        // .returnBundle(Bundle.class)//
        // .include(Task.INCLUDE_BASED_ON) // serviceRequest
        // .where(Task.STATUS.exactly().code(TaskStatus.ACCEPTED.toCode()))//
        // .where(Task.REQUESTER.hasAnyOfIds(remoteStoreIdentifier));
        for (UUID referralTaskUuid : referralService.getSentReferralUuids()) {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportResultsPath",
                    "searching for results for Task ID " + referralTaskUuid);
            try {
                IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                        .forResource(Task.class) //
                        .returnBundle(Bundle.class) //
                        .include(Task.INCLUDE_BASED_ON) // serviceRequest
                        .include(ServiceRequest.INCLUDE_REQUESTER.asRecursive()) // serviceRequest
                        .where(Task.STATUS.exactly().code(TaskStatus.ACCEPTED.toCode())) //
                        .where(Task.RES_ID.exactly().identifier(referralTaskUuid.toString()));
                Bundle originalTasksBundle = searchQuery.execute();
                if (originalTasksBundle.hasEntry()) {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportResultsPath",
                            "received bundle with " + originalTasksBundle.getEntry().size() + " entries for Task ID "
                                    + referralTaskUuid);
                } else {
                    LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportResultsPath",
                            "received bundle with 0 entries for Task ID " + referralTaskUuid);
                }
                Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest = new HashMap<>();
                for (BundleEntryComponent bundleEntry : originalTasksBundle.getEntry()) {
                    if (bundleEntry.hasResource()) {
                        try {
                            addOriginalReferralObject(bundleEntry, originalReferralObjectsByServiceRequest);
                        } catch (RuntimeException e) {
                            LogEvent.logError("could not import result for: " + bundleEntry.getResource().getId(), e);
                        }
                    }
                }
                if (originalReferralObjectsByServiceRequest.size() > 0) {
                    searchQuery = sourceFhirClient.search() //
                            .forResource(ServiceRequest.class) //
                            .returnBundle(Bundle.class) //
                            // .revInclude(Task.INCLUDE_BASED_ON)//
                            // .include(ServiceRequest.INCLUDE_SPECIMEN) // specimen
                            .revInclude(Observation.INCLUDE_BASED_ON.asRecursive()) //
                            .revInclude(DiagnosticReport.INCLUDE_BASED_ON.asRecursive()) //
                            .where(ServiceRequest.STATUS.exactly().code(ServiceRequestStatus.COMPLETED.toCode()))
                            .where(ServiceRequest.BASED_ON
                                    .hasAnyOfIds(originalReferralObjectsByServiceRequest.keySet()));
                    originalTasksBundle = searchQuery.execute();

                    Map<String, ReferralResultsImportObjects> resultImportByServiceRequest = new HashMap<>();
                    for (BundleEntryComponent bundleEntry : originalTasksBundle.getEntry()) {
                        if (bundleEntry.hasResource()) {
                            try {
                                addResultImportObject(bundleEntry, resultImportByServiceRequest,
                                        originalReferralObjectsByServiceRequest);
                            } catch (RuntimeException e) {
                                LogEvent.logError(e);
                                LogEvent.logError("could not import result for: " + bundleEntry.getResource().getId(),
                                        e);
                            }
                        }
                    }

                    for (Entry<String, ReferralResultsImportObjects> resultsImportEntry : resultImportByServiceRequest
                            .entrySet()) {
                        try {
                            fhirReferralService.setReferralResult(resultsImportEntry.getValue());
                        } catch (RuntimeException e) {
                            LogEvent.logError(e);
                            LogEvent.logError(
                                    "could not import result for ServiceRequest: " + resultsImportEntry.getKey(), e);
                        }
                    }
                }

            } catch (RuntimeException e) {
                LogEvent.logError(e);
                LogEvent.logError("could not import result for referral with UUID: " + referralTaskUuid, e);
            }
        }
    }

    private void addOriginalReferralObject(BundleEntryComponent bundleEntry,
            Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest) {
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.ServiceRequest)) {
            ServiceRequest originalServiceRequest = (ServiceRequest) bundleEntry.getResource();
            String serviceRequestId = originalServiceRequest.getIdElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.serviceRequests = Arrays.asList(originalServiceRequest);
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.QuestionnaireResponse)) {
            QuestionnaireResponse originalQResponse = (QuestionnaireResponse) bundleEntry.getResource();
            String serviceRequestId = originalQResponse.getBasedOnFirstRep().getReferenceElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.questionnaireResponses = Arrays.asList(originalQResponse);
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
        // used wrong id to match so commented out
        // if
        // (bundleEntry.getResource().getResourceType().equals(ResourceType.Practitioner))
        // {
        // Practitioner originalPractitioner = (Practitioner) bundleEntry.getResource();
        // String practitionerId = originalPractitioner.getIdElement().getIdPart();
        // OriginalReferralObjects referralObjects =
        // originalReferralObjectsByServiceRequest
        // .getOrDefault(practitionerId, new OriginalReferralObjects());
        // referralObjects.requestors = Arrays.asList(originalPractitioner);
        // originalReferralObjectsByServiceRequest.put(practitionerId, referralObjects);
        // }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.Task)) {
            Task referralTask = (Task) bundleEntry.getResource();
            String serviceRequestId = referralTask.getBasedOnFirstRep().getReferenceElement().getIdPart();
            OriginalReferralObjects referralObjects = originalReferralObjectsByServiceRequest
                    .getOrDefault(serviceRequestId, new OriginalReferralObjects());
            referralObjects.task = referralTask;
            originalReferralObjectsByServiceRequest.put(serviceRequestId, referralObjects);
        }
    }

    private void addResultImportObject(BundleEntryComponent bundleEntry,
            Map<String, ReferralResultsImportObjects> resultImportByServiceRequest,
            Map<String, OriginalReferralObjects> originalReferralObjectsByServiceRequest) {
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.ServiceRequest)) {
            ServiceRequest srBasedOnOriginalSR = (ServiceRequest) bundleEntry.getResource();
            String srId = srBasedOnOriginalSR.getIdElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.serviceRequest = srBasedOnOriginalSR;
            importObjects.originalReferralObjects = originalReferralObjectsByServiceRequest
                    .get(srBasedOnOriginalSR.getBasedOnFirstRep().getReferenceElement().getIdPart());

            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.Observation)) {
            Observation observation = (Observation) bundleEntry.getResource();

            String srId = observation.getBasedOnFirstRep().getReferenceElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.observations.add(observation);
            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
        if (bundleEntry.getResource().getResourceType().equals(ResourceType.DiagnosticReport)) {
            DiagnosticReport diagnosticReport = (DiagnosticReport) bundleEntry.getResource();

            String srId = diagnosticReport.getBasedOnFirstRep().getReferenceElement().getIdPart();
            ReferralResultsImportObjects importObjects = resultImportByServiceRequest.getOrDefault(srId,
                    new ReferralResultsImportObjects());
            importObjects.diagnosticReport = diagnosticReport;
            resultImportByServiceRequest.putIfAbsent(srId, importObjects);
        }
    }

    private void beginTaskImportOrderPath(String remoteStorePath) {
        if (fhirConfig.getRemoteStoreIdentifier().isEmpty()) {
            return;
        }

        List<Bundle> importBundles = new ArrayList<>();
        LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath", "searching for Tasks");
        IGenericClient sourceFhirClient = fhirUtil.getFhirClient(remoteStorePath);
        IQuery<Bundle> searchQuery = sourceFhirClient.search() //
                .forResource(Task.class) //
                .returnBundle(Bundle.class) //
                // TODO use include
                // .include(Task.INCLUDE_PATIENT)//
                // .include(Task.INCLUDE_BASED_ON)//
                .where(Task.STATUS.exactly().code(TaskStatus.REQUESTED.toCode())) //
                .where(Task.OWNER.hasAnyOfIds(fhirConfig.getRemoteStoreIdentifier()));
        Bundle importBundle = searchQuery.execute();
        importBundles.add(importBundle);
        if (importBundle.hasEntry()) {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                    "received bundle with " + importBundle.getEntry().size() + " entries");
        } else {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                    "received bundle with 0 entries");
        }

        while (importBundle.getLink(IBaseBundle.LINK_NEXT) != null) {
            LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath", "following next link");
            importBundle = sourceFhirClient.loadPage().next(importBundle).execute();
            importBundles.add(importBundle);
            if (importBundle.hasEntry()) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                        "received bundle with " + importBundle.getEntry().size() + " entries");
            } else {
                LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                        "received bundle with 0 entries");
            }
        }

        for (Bundle bundle : importBundles) {
            for (BundleEntryComponent bundleComponent : bundle.getEntry()) {
                if (bundleComponent.hasResource()
                        && ResourceType.Task.equals(bundleComponent.getResource().getResourceType())) {

                    Task remoteTask = (Task) bundleComponent.getResource();
                    try {
                        processTaskImportOrder(remoteTask, remoteStorePath, sourceFhirClient, bundle);
                    } catch (RuntimeException | FhirLocalPersistingException e) {
                        LogEvent.logError(e);
                        LogEvent.logError(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                                "could not process Task with identifier : " + remoteTask.getId());
                    } catch (Exception e) {
                        // General catch block for any other unexpected exceptions
                        LogEvent.logError(e);
                        LogEvent.logError(this.getClass().getSimpleName(), "beginTaskImportOrderPath",
                                "Unexpected error while processing Task with identifier : " + remoteTask.getId());
                    }
                }
            }
        }
    }

    private void processTaskImportOrder(Task remoteTask, String remoteStorePath, IGenericClient sourceFhirClient,
            Bundle bundle) throws FhirLocalPersistingException {
        // TODO use fhirPersistenceService
        // should contain the Patient, the ServiceRequest, and the Task
        OriginalReferralObjects localObjects = saveRemoteTaskAsLocalTask(sourceFhirClient, remoteTask, bundle,
                remoteStorePath);

        Task taskBasedOnRemoteTask = getLocalTaskBasedOnTask(remoteTask, remoteStorePath);
        if (taskBasedOnRemoteTask == null) {
            taskBasedOnRemoteTask = saveTaskBasedOnRemoteTask(sourceFhirClient, remoteTask, bundle, remoteStorePath);
        }

        List<ServiceRequest> serviceRequestList = localObjects.serviceRequests;
        Patient patient = localObjects.patient;

        if (patient == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "processTaskImportOrder",
                    "no local patients found for Task " + localObjects.task.getId());
        }
        if (serviceRequestList.size() == 0) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "processTaskImportOrder",
                    "no local serviceRequests found for Task " + localObjects.task.getId());
        }

        if (localObjects.task.getStatus() == null || localObjects.task.getStatus().equals(TaskStatus.REQUESTED)) {
            Boolean taskOrderAcceptedFlag = false;
            for (ServiceRequest serviceRequest : serviceRequestList) {
                String taskId = remoteTask.getIdElement().getIdPart();
                String serviceRequestId = serviceRequest.getIdElement().getIdPart();
                if (runServiceRequestImportSafely(taskId, serviceRequestId, () -> {
                    if (specialStainOrderService.isStainOrder(serviceRequestId)) {
                        // Ordered from a case here only to bill the stain; the case already exists.
                        return true;
                    }
                    TaskInterpreter interpreter = SpringContext.getBean(TaskInterpreter.class);
                    // Interpret once per ServiceRequest; program routing and the electronic-order
                    // path
                    // both reuse this result (TaskWorker skips a second interpret when results are
                    // set).
                    List<InterpreterResults> interpretResults = interpreter.interpret(remoteTask, serviceRequest,
                            patient);

                    // When enabled, an order whose test belongs to a program (e.g. Pathology) is
                    // created directly as a program case on that program's dashboard, instead of an
                    // electronic order, so it never appears in the Electronic Orders list.
                    if (routeProgramOrdersFromFhirEnabled()) {
                        Program program = resolveProgramForImportedTest(interpreter.getTest());
                        if (program != null) {
                            if (!interpretResults.isEmpty() && interpretResults.get(0) == InterpreterResults.OK) {
                                UUID questionnaireResponseUuid = resolveProgramQuestionnaireResponseUuid(serviceRequest,
                                        localObjects);
                                // Do not treat ServiceRequest.authoredOn as specimen collection — EMR
                                // pathology/cytology orders arrive uncollected; the lab collects later.
                                Provider requestingProvider = resolveRequestingProvider(serviceRequest, localObjects);
                                String programSubtypeText = resolveProgramSubtypeText(serviceRequest,
                                        localObjects.observations);
                                programSampleImportService.createProgramSampleFromImport(program, interpreter.getTest(),
                                        interpreter.getMessagePatient(), interpreter.getOrderPriority(),
                                        serviceRequestId, questionnaireResponseUuid, null, requestingProvider,
                                        programSubtypeText);
                                return true;
                            }
                            // No e-order / no case; Task still REJECTED for EMR. Log for ops diagnosis.
                            LogEvent.logError(this.getClass().getSimpleName(), "processTaskImportOrder",
                                    "program order not created: interpret="
                                            + (interpretResults.isEmpty() ? "EMPTY" : interpretResults.get(0))
                                            + " task=" + taskId + " serviceRequest=" + serviceRequestId + " program="
                                            + program.getProgramName() + " test="
                                            + (interpreter.getTest() != null ? interpreter.getTest().getLoinc() : null)
                                            + " referringOrder=" + interpreter.getReferringOrderNumber());
                            return false;
                        }
                    }

                    TaskWorker worker = new TaskWorker(remoteTask,
                            fhirContext.newJsonParser().encodeResourceToString(remoteTask), serviceRequest, patient);

                    worker.setInterpreter(interpreter);
                    worker.setInterpretResults(interpretResults);
                    worker.setExistanceChecker(SpringContext.getBean(DBOrderExistanceChecker.class));
                    worker.setPersister(SpringContext.getBean(IOrderPersister.class));

                    return worker.handleOrderRequest() == TaskResult.OK;
                })) {
                    taskOrderAcceptedFlag = true;
                }
            }

            TaskStatus taskStatus = taskStatusAfterServiceRequestImports(taskOrderAcceptedFlag);
            localObjects.task.setStatus(taskStatus);
            if (remoteStoreUpdateStatus.isPresent() && remoteStoreUpdateStatus.get()) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "beginTaskPath",
                        "updating remote status to " + taskStatus);

                // Don't rely on localObjects.task (it is stale).
                // Fetch the current version directly from the server.
                Task latestRemoteTask = sourceFhirClient.read().resource(Task.class)
                        .withId(remoteTask.getIdElement().getIdPart()).execute();

                // Set the status on the FRESH object
                latestRemoteTask.setStatus(taskStatus);

                LogEvent.logInfo(this.getClass().getSimpleName(), "beginTaskPath",
                        "Updating task using refreshed version: " + latestRemoteTask.getMeta().getVersionId());

                // Perform the update using the fresh version (Version 2 -> Version 3)
                sourceFhirClient.update().resource(latestRemoteTask).execute();
            }
            IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
            localFhirClient.update().resource(localObjects.task).execute();
            // taskBasedOnRemoteTask.setStatus(taskStatus);
            // localFhirClient.update().resource(taskBasedOnRemoteTask).execute();
        }
    }

    /**
     * Runs one ServiceRequest import attempt. Returns its accepted flag, or false
     * if it threw — so a single failure cannot leave the remote Task stuck in
     * REQUESTED (infinite poll retry).
     */
    @FunctionalInterface
    interface ServiceRequestImportAttempt {
        boolean run() throws Exception;
    }

    static boolean runServiceRequestImportSafely(String taskId, String serviceRequestId,
            ServiceRequestImportAttempt attempt) {
        try {
            return attempt.run();
        } catch (Exception e) {
            LogEvent.logError(e);
            LogEvent.logError(FhirApiWorkFlowServiceImpl.class.getSimpleName(), "processTaskImportOrder",
                    "failed processing serviceRequest=" + serviceRequestId + " task=" + taskId + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * ACCEPTED if any SR was accepted; otherwise REJECTED so the poller stops
     * retrying.
     */
    static TaskStatus taskStatusAfterServiceRequestImports(boolean anyAccepted) {
        return anyAccepted ? TaskStatus.ACCEPTED : TaskStatus.REJECTED;
    }

    private boolean routeProgramOrdersFromFhirEnabled() {
        return ConfigurationProperties.getInstance().isPropertyValueEqual(Property.ROUTE_PROGRAM_ORDERS_FROM_FHIR,
                "true");
    }

    private Program resolveProgramForImportedTest(Test test) {
        if (test == null || test.getTestSection() == null) {
            return null;
        }
        return programService.getProgramByTestSectionId(test.getTestSection().getId());
    }

    /**
     * Builds a QuestionnaireResponse from the order's context Observations
     * ({@code ServiceRequest.supportingInfo}) and returns its local FHIR store id
     * for linking onto the program sample. This is the only order-form transport:
     * labonfhir pushes discrete Observations; OpenELIS synthesizes the QR the case
     * view already knows how to render. Returns null when no context observations
     * were sent or on any failure (never blocks import).
     */
    private UUID resolveProgramQuestionnaireResponseUuid(ServiceRequest serviceRequest,
            OriginalReferralObjects localObjects) {
        return synthesizeQuestionnaireResponseFromObservations(serviceRequest, localObjects.observations);
    }

    /**
     * Reads the order form's sample type out of the context Observations
     * ({@code ServiceRequest.supportingInfo}) so cytopathology can open the case as
     * the right subtype (FNAC / Image-guided FNAC / Pap smear / Fluid). Null when
     * the order carried none.
     */
    static String resolveProgramSubtypeText(ServiceRequest serviceRequest, List<Observation> observations) {
        if (serviceRequest == null || observations == null || observations.isEmpty()) {
            return null;
        }
        List<String> observationIds = getSupportingInfoObservationIds(Arrays.asList(serviceRequest));
        for (Observation observation : observations) {
            if (!observationIds.contains(observation.getIdElement().getIdPart())) {
                continue;
            }
            String label = observationLabel(observation);
            if (label == null || !label.toLowerCase().contains("sample type")) {
                continue;
            }
            String value = observationValueText(observation);
            if (!GenericValidator.isBlankOrNull(value)) {
                return value;
            }
        }
        return null;
    }

    /**
     * Resolves the ordering physician from ServiceRequest.requester so program-case
     * import can persist SampleRequester / SampleHuman.provider (Reception
     * "Requesting physician").
     */
    private Provider resolveRequestingProvider(ServiceRequest serviceRequest, OriginalReferralObjects localObjects) {
        if (serviceRequest == null || !serviceRequest.hasRequester()
                || GenericValidator.isBlankOrNull(serviceRequest.getRequester().getReferenceElement().getIdPart())) {
            return null;
        }
        String practitionerId = serviceRequest.getRequester().getReferenceElement().getIdPart();
        try {
            UUID fhirUuid = UUID.fromString(practitionerId);
            Provider existing = providerService.getProviderByFhirId(fhirUuid);
            if (existing != null) {
                return existing;
            }
            Practitioner practitioner = null;
            if (localObjects != null && localObjects.requestors != null) {
                for (Practitioner candidate : localObjects.requestors) {
                    if (practitionerId.equals(candidate.getIdElement().getIdPart())) {
                        practitioner = candidate;
                        break;
                    }
                }
            }
            if (practitioner == null) {
                return null;
            }
            Provider transformed = fhirTransformService.transformToProvider(practitioner);
            return providerService.insertOrUpdateProviderByFhirUuid(transformed.getFhirUuid(), transformed);
        } catch (RuntimeException e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "resolveRequestingProvider",
                    "could not resolve requesting provider for ServiceRequest "
                            + serviceRequest.getIdElement().getIdPart() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Builds a QuestionnaireResponse from the order's context Observations
     * (ServiceRequest.supportingInfo) -- one item per observation, its concept name
     * as the item text and its value as the answer -- and persists it to the local
     * FHIR store so the program case view can render the order context. Returns the
     * new local id, or null when there are no context observations or on any
     * failure (never blocks the order import).
     */
    private UUID synthesizeQuestionnaireResponseFromObservations(ServiceRequest serviceRequest,
            List<Observation> observations) {
        try {
            QuestionnaireResponse questionnaireResponse = buildQuestionnaireResponseFromObservations(serviceRequest,
                    observations);
            if (questionnaireResponse == null) {
                return null;
            }
            fhirPersistanceService.updateFhirResourceInFhirStore(questionnaireResponse);
            return UUID.fromString(questionnaireResponse.getIdElement().getIdPart());
        } catch (Exception e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "synthesizeQuestionnaireResponseFromObservations",
                    "could not synthesize questionnaire response for ServiceRequest "
                            + serviceRequest.getIdElement().getIdPart() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Pure builder for the program-order form view: turns
     * ServiceRequest.supportingInfo Observations into a QuestionnaireResponse the
     * case UI can render. Package-private / static for unit testing. Returns null
     * when there is nothing to show (no observations, none linked, or no
     * displayable values).
     */
    static QuestionnaireResponse buildQuestionnaireResponseFromObservations(ServiceRequest serviceRequest,
            List<Observation> observations) {
        if (serviceRequest == null || observations == null || observations.isEmpty()) {
            return null;
        }
        List<String> observationIds = getSupportingInfoObservationIds(Arrays.asList(serviceRequest));
        QuestionnaireResponse questionnaireResponse = new QuestionnaireResponse();
        UUID id = UUID.randomUUID();
        questionnaireResponse.setId(id.toString());
        questionnaireResponse.setStatus(QuestionnaireResponse.QuestionnaireResponseStatus.COMPLETED);
        questionnaireResponse.addBasedOn(
                new Reference(ResourceType.ServiceRequest + "/" + serviceRequest.getIdElement().getIdPart()));
        int itemCount = 0;
        for (Observation observation : observations) {
            if (!observationIds.contains(observation.getIdElement().getIdPart())) {
                continue;
            }
            String value = observationValueText(observation);
            if (GenericValidator.isBlankOrNull(value)) {
                continue;
            }
            QuestionnaireResponse.QuestionnaireResponseItemComponent item = questionnaireResponse.addItem();
            item.setLinkId(observationLinkId(observation));
            item.setText(observationLabel(observation));
            item.addAnswer().setValue(new StringType(value));
            itemCount++;
        }
        return itemCount == 0 ? null : questionnaireResponse;
    }

    /**
     * The human-readable label for an observation's concept (its code
     * text/display).
     */
    static String observationLabel(Observation observation) {
        if (observation.hasCode()) {
            CodeableConcept code = observation.getCode();
            if (!GenericValidator.isBlankOrNull(code.getText())) {
                return code.getText();
            }
            if (code.hasCoding() && !GenericValidator.isBlankOrNull(code.getCodingFirstRep().getDisplay())) {
                return code.getCodingFirstRep().getDisplay();
            }
        }
        return "";
    }

    /**
     * A stable linkId for a synthesized questionnaire item: the concept code, else
     * the obs id.
     */
    static String observationLinkId(Observation observation) {
        if (observation.hasCode() && observation.getCode().hasCoding()
                && !GenericValidator.isBlankOrNull(observation.getCode().getCodingFirstRep().getCode())) {
            return observation.getCode().getCodingFirstRep().getCode();
        }
        return observation.getIdElement().getIdPart();
    }

    /** The observation's value as display text (string, coded, or quantity). */
    static String observationValueText(Observation observation) {
        if (observation.hasValueStringType()) {
            return observation.getValueStringType().getValue();
        }
        if (observation.hasValueCodeableConcept()) {
            CodeableConcept value = observation.getValueCodeableConcept();
            if (!GenericValidator.isBlankOrNull(value.getText())) {
                return value.getText();
            }
            if (value.hasCoding()) {
                return value.getCodingFirstRep().getDisplay();
            }
        }
        if (observation.hasValueQuantity() && observation.getValueQuantity().getValue() != null) {
            return observation.getValueQuantity().getValue().toPlainString();
        }
        return null;
    }

    private Task getLocalTaskBasedOnTask(Task remoteTask, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search().forResource(Task.class)
                .where(Task.BASED_ON
                        .hasAnyOfIds(ResourceType.Task.toString() + "/" + remoteTask.getIdElement().getIdPart()))
                .returnBundle(Bundle.class).execute();
        return (Task) localBundle.getEntryFirstRep().getResource();
    }

    private Task saveTaskBasedOnRemoteTask(IGenericClient fhirClient, Task remoteTask, Bundle bundle,
            String remoteStorePath) {
        Task taskBasedOnRemoteTask = new Task();
        taskBasedOnRemoteTask.setId(UUID.randomUUID().toString());
        Reference reference = new Reference();
        String referenceString = remoteStorePath;
        if (!referenceString.endsWith("/")) {
            referenceString = referenceString + "/";
        }
        referenceString = referenceString + ResourceType.Task.toString() + "/" + remoteTask.getIdElement().getIdPart();
        if (referenceString.endsWith("null")) {
            LogEvent.logWarn(this.getClass().getName(), "saveTaskBasedOnRemoteTask",
                    "remote task has a null identifier: " + remoteTask.getId());
        }
        reference.setReference(referenceString);
        taskBasedOnRemoteTask.addBasedOn(reference);

        MethodOutcome outcome = fhirUtil.getFhirClient(localFhirStorePath).update().resource(taskBasedOnRemoteTask)
                .execute();

        return (Task) outcome.getResource();
    }

    private OriginalReferralObjects saveRemoteTaskAsLocalTask(IGenericClient sourceFhirClient, Task remoteTask,
            Bundle bundle, String remoteStorePath) throws FhirLocalPersistingException {
        FhirOperations fhirOperations = new FhirOperations();
        OriginalReferralObjects objects = new OriginalReferralObjects();

        List<ServiceRequest> remoteServiceRequests = getBasedOnServiceRequestsFromServer(sourceFhirClient, remoteTask);
        List<QuestionnaireResponse> remoteQResponses = getQuestionnaireResponsesForServiceRequestsFromServer(
                sourceFhirClient, remoteServiceRequests);
        List<Specimen> remoteSpecimens = getSpecimenForServiceRequestsFromServer(sourceFhirClient,
                remoteServiceRequests);
        List<Practitioner> remoteRequesters = getRequestorsForServiceRequestsFromServer(sourceFhirClient,
                remoteServiceRequests);
        Patient remotePatientForTask = getForPatientFromServer(sourceFhirClient, remoteTask);
        Location remoteTaskLocation = getTaskLocationFromServer(sourceFhirClient, remoteTask);
        if (remoteTaskLocation != null) {
            Organization localOrganization = organizationService
                    .getOrganizationByFhirId(remoteTaskLocation.getIdElement().getIdPart());
            if (localOrganization == null) {
                Organization newOrg = new Organization();
                if (remoteTaskLocation.hasName()) {
                    newOrg.setOrganizationName(remoteTaskLocation.getName());
                }
                newOrg.setFhirUuid(UUID.fromString(remoteTaskLocation.getIdElement().getIdPart()));
                newOrg.setIsActive(IActionConstants.YES);
                newOrg.setMlsLabFlag(IActionConstants.NO);
                newOrg.setMlsSentinelLabFlag(IActionConstants.NO);
                organizationService.save(newOrg);
                organizationService.linkOrganizationAndType(newOrg, TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
            }
        }
        if (remotePatientForTask == null) {
            remotePatientForTask = getForPatientFromServer(sourceFhirClient, remoteServiceRequests);
        }
        List<Condition> remoteDiagnoses = getReasonReferenceDiagnosesFromServer(sourceFhirClient,
                remoteServiceRequests);
        List<Observation> remoteObservations = getSupportingInfoObservationsFromServer(sourceFhirClient,
                remoteServiceRequests);
        Practitioner remotePractitionerForTask = getPractitionerFromServer(sourceFhirClient, remoteTask);
        if (remotePractitionerForTask != null) {
            Provider provider = providerService
                    .getProviderByFhirId(UUID.fromString(remotePractitionerForTask.getIdElement().getIdPart()));
            if (provider == null || !providerService.getProviderByFhirId(provider.getFhirUuid()).isDesynchronized()) {
                provider = fhirTransformService.transformToProvider(remotePractitionerForTask);
                providerService.insertOrUpdateProviderByFhirUuid(provider.getFhirUuid(), provider);
            }
        }
        String originalRemoteTaskId = remoteTask.getIdElement().getIdPart();
        Optional<Task> existingLocalTask = getTaskWithSameIdentifier(remoteTask, remoteStorePath);
        if (existingLocalTask.isEmpty()) {
            objects.task = remoteTask.addIdentifier(createIdentifierToRemoteResource(remoteTask, remoteStorePath));
            // localTask.setStatus(TaskStatus.ACCEPTED);
            // localTask.setId(UUID.randomUUID().toString());
            fhirOperations.updateResources.put(objects.task.getIdElement().getIdPart(), objects.task);
        } else {
            objects.task = existingLocalTask.get();
        }

        // if (localTask.hasEncounter()) {
        // replaceLocalReferenceWithAbsoluteReference(remoteStorePath,
        // localTask.getEncounter());
        // }
        // if (localTask.hasOwner()) {
        // replaceLocalReferenceWithAbsoluteReference(remoteStorePath,
        // localTask.getOwner());
        // }

        // ServiceRequests
        objects.serviceRequests = new ArrayList<>();
        for (ServiceRequest remoteBasedOn : remoteServiceRequests) {
            ServiceRequest localServiceRequest;
            Optional<ServiceRequest> existingLocalBasedOn = getServiceRequestWithSameIdentifier(remoteBasedOn,
                    remoteStorePath);
            if (existingLocalBasedOn.isEmpty()) {
                localServiceRequest = remoteBasedOn
                        .addIdentifier(createIdentifierToRemoteResource(remoteBasedOn, remoteStorePath));
                // fhirOperations.createResources.add(localServiceRequest);
                fhirOperations.updateResources.put(localServiceRequest.getIdElement().getIdPart(), localServiceRequest);
            } else {
                localServiceRequest = existingLocalBasedOn.get();
            }

            //
            // localTask.addBasedOn(fhirTransformService.createReferenceFor(localServiceRequest));
            objects.serviceRequests.add(localServiceRequest);
        }

        // QuestionnaireResponse
        objects.questionnaireResponses = new ArrayList<>();
        for (QuestionnaireResponse qResponse : remoteQResponses) {
            QuestionnaireResponse localQResponse = qResponse;
            fhirOperations.updateResources.put(localQResponse.getIdElement().getIdPart(), localQResponse);
            // questionnaireResponse only has one identifier so we can't add identifiers to
            // the
            // list like other objects
            // Optional<QuestionnaireResponse> existingLocalBasedOn =
            // getQuestionnaireResponseWithSameIdentifier(qResponse,
            // remoteStorePath);
            // if (existingLocalBasedOn.isEmpty()) {
            // localQResponse = qResponse
            // .addIdentifier(createIdentifierToRemoteResource(qResponse,
            // remoteStorePath));
            //// fhirOperations.createResources.add(localServiceRequest);
            //
            // fhirOperations.updateResources.put(localQResponse.getIdElement().getIdPart(),
            // localQResponse);
            // } else {
            // localQResponse = existingLocalBasedOn.get();
            // }

            //
            // localTask.addBasedOn(fhirTransformService.createReferenceFor(localServiceRequest));
            objects.questionnaireResponses.add(localQResponse);
        }

        // Specimen
        objects.specimens = new ArrayList<>();
        for (Specimen remoteSpecimen : remoteSpecimens) {
            Specimen localSpecimen;
            Optional<Specimen> existingLocalSpecimen = getSpecimenWithSameIdentifier(remoteSpecimen, remoteStorePath);
            if (existingLocalSpecimen.isEmpty()) {
                localSpecimen = remoteSpecimen
                        .addIdentifier(createIdentifierToRemoteResource(remoteSpecimen, remoteStorePath));
                // fhirOperations.createResources.add(localSpecimen);
                fhirOperations.updateResources.put(localSpecimen.getIdElement().getIdPart(), localSpecimen);
            } else {
                localSpecimen = existingLocalSpecimen.get();
            }
            objects.specimens.add(localSpecimen);
        }

        // Diagnosis (Condition) - the order's referring diagnoses, resolved from the
        // ServiceRequest.reasonReference link set by OpenMRS's labonfhir module (the
        // FHIR-standard way to tie a lab order to the diagnosis it was placed for).
        objects.diagnoses = new ArrayList<>();
        for (Condition remoteDiagnosis : remoteDiagnoses) {
            Condition localDiagnosis;
            Optional<Condition> existingLocalDiagnosis = getConditionWithSameIdentifier(remoteDiagnosis,
                    remoteStorePath);
            if (existingLocalDiagnosis.isEmpty()) {
                localDiagnosis = remoteDiagnosis
                        .addIdentifier(createIdentifierToRemoteResource(remoteDiagnosis, remoteStorePath));
            } else {
                localDiagnosis = existingLocalDiagnosis.get();
            }
            objects.diagnoses.add(localDiagnosis);
        }

        // Order-time context Observations (ServiceRequest.supportingInfo). Kept in
        // memory for the
        // program-order branch to synthesize the case's questionnaire response from;
        // not re-persisted
        // to the local store (the synthesized QuestionnaireResponse carries their
        // content).
        objects.observations = remoteObservations;

        // Patient
        // Patient forPatient = getForPatientFromBundle(bundle, remoteTask);
        Optional<Patient> existingLocalPatient = getPatientWithSameServiceIdentifier(remotePatientForTask,
                remoteStorePath);
        if (existingLocalPatient.isEmpty()) {
            objects.patient = remotePatientForTask
                    .addIdentifier(createIdentifierToRemoteResource(remotePatientForTask, remoteStorePath));
            // localForPatient.addLink(new
            // PatientLinkComponent().setType(LinkType.SEEALSO).setOther(patient));
            // fhirOperations.createResources.add(localPatient);
            fhirOperations.updateResources.put(objects.patient.getIdElement().getIdPart(), objects.patient);
        } else {
            objects.patient = existingLocalPatient.get();
            // patient already exists so we should update the reference to ours
        }
        objects.task.setFor(fhirTransformService.createReferenceFor(objects.patient));
        for (ServiceRequest serviceRequest : objects.serviceRequests) {
            serviceRequest.setSubject(fhirTransformService.createReferenceFor(objects.patient));
        }
        for (Condition diagnosis : objects.diagnoses) {
            diagnosis.setSubject(fhirTransformService.createReferenceFor(objects.patient));
            fhirOperations.updateResources.put(diagnosis.getIdElement().getIdPart(), diagnosis);
        }

        // Task Practitioner
        // Patient forPatient = getForPatientFromBundle(bundle, remoteTask);
        if (remotePractitionerForTask != null) {
            Optional<Practitioner> existingLocalPractitioner = getPractitionerWithSameServiceIdentifier(
                    remotePractitionerForTask, remoteStorePath);
            if (existingLocalPractitioner.isEmpty()) {
                objects.practitioner = remotePractitionerForTask
                        .addIdentifier(createIdentifierToRemoteResource(remotePractitionerForTask, remoteStorePath));
                // fhirOperations.createResources.add(localPractitioner);
                fhirOperations.updateResources.put(objects.practitioner.getIdElement().getIdPart(),
                        objects.practitioner);
            } else {
                objects.practitioner = existingLocalPractitioner.get();
                // Practitioner already exists so we should update the reference to ours
            }
            objects.task.setRequester(fhirTransformService.createReferenceFor(objects.practitioner));
        }

        // ServiceRequest Requester
        objects.requestors = new ArrayList<>();
        for (Practitioner remotePractitioner : remoteRequesters) {
            Practitioner localPractitioner;
            Optional<Practitioner> existingLocalRequester = getProviderWithSameIdentifier(remotePractitioner,
                    remoteStorePath);
            if (existingLocalRequester.isEmpty()) {
                localPractitioner = remotePractitioner
                        .addIdentifier(createIdentifierToRemoteResource(remotePractitioner, remoteStorePath));
                // fhirOperations.createResources.add(localSpecimen);
                fhirOperations.updateResources.put(localPractitioner.getIdElement().getIdPart(), localPractitioner);
            } else {
                localPractitioner = existingLocalRequester.get();
            }
            objects.requestors.add(localPractitioner);
        }

        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "creating local copies of the remote fhir objects relating to Task: " + originalRemoteTaskId);
        // Run the transaction
        fhirPersistanceService.createUpdateFhirResourcesInFhirStore(fhirOperations);
        return objects;
    }

    private Optional<Specimen> getSpecimenWithSameIdentifier(Specimen specimen, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Specimen.class) //
                .where(Specimen.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        specimen.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Specimen.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found specimen with same identifier as " + specimen.getIdElement().getIdPart());
                return Optional.of((Specimen) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no specimen with same identifier " + specimen.getIdElement().getIdPart());
        return Optional.empty();
    }

    /**
     * Fetches the referring-diagnosis Conditions an order was placed for, following
     * the {@code ServiceRequest.reasonReference} links that OpenMRS's labonfhir
     * module stamps onto each order (the FHIR-standard order-to-diagnosis link).
     * Each referenced Condition is read from the source server by id; duplicates
     * (the same diagnosis referenced by several service requests) are fetched once.
     * A failure reading any single Condition is skipped rather than failing the
     * whole order import.
     */
    List<Condition> getReasonReferenceDiagnosesFromServer(IGenericClient fhirClient,
            List<ServiceRequest> serviceRequests) {
        List<Condition> diagnoses = new ArrayList<>();
        Set<String> fetchedIds = new HashSet<>();
        for (String conditionId : getReasonReferenceConditionIds(serviceRequests)) {
            if (!fetchedIds.add(conditionId)) {
                continue;
            }
            try {
                Condition condition = fhirClient.read().resource(Condition.class).withId(conditionId).execute();
                if (condition != null) {
                    diagnoses.add(condition);
                }
            } catch (RuntimeException e) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "getReasonReferenceDiagnosesFromServer",
                        "could not fetch referring diagnosis Condition/" + conditionId + ": " + e.getMessage());
            }
        }
        return diagnoses;
    }

    /**
     * Collects the distinct-in-order Condition ids referenced by the given service
     * requests' {@code reasonReference}s, keeping only references that actually
     * point at a Condition.
     */
    static List<String> getReasonReferenceConditionIds(List<ServiceRequest> serviceRequests) {
        List<String> conditionIds = new ArrayList<>();
        for (ServiceRequest serviceRequest : serviceRequests) {
            for (Reference reason : serviceRequest.getReasonReference()) {
                String resourceType = reason.getReferenceElement().getResourceType();
                String id = reason.getReferenceElement().getIdPart();
                if (!GenericValidator.isBlankOrNull(id) && ResourceType.Condition.name().equals(resourceType)) {
                    conditionIds.add(id);
                }
            }
        }
        return conditionIds;
    }

    /**
     * Fetches the order-time context Observations (specimen site, clinical history,
     * findings, ...) an order carries, following the
     * {@code ServiceRequest.supportingInfo} links that the ordering side
     * (labonfhir) stamps onto each program order (the FHIR-standard
     * order-to-supporting-info link). Each referenced Observation is read from the
     * source server by id; duplicates (the same observation referenced by several
     * service requests) are fetched once. A failure reading any single Observation
     * is skipped rather than failing the whole order import.
     */
    List<Observation> getSupportingInfoObservationsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> serviceRequests) {
        List<Observation> observations = new ArrayList<>();
        Set<String> fetchedIds = new HashSet<>();
        for (String observationId : getSupportingInfoObservationIds(serviceRequests)) {
            if (!fetchedIds.add(observationId)) {
                continue;
            }
            try {
                Observation observation = fhirClient.read().resource(Observation.class).withId(observationId).execute();
                if (observation != null) {
                    observations.add(observation);
                }
            } catch (RuntimeException e) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "getSupportingInfoObservationsFromServer",
                        "could not fetch context Observation/" + observationId + ": " + e.getMessage());
            }
        }
        return observations;
    }

    /**
     * Collects the distinct-in-order Observation ids referenced by the given
     * service requests' {@code supportingInfo}s, keeping only references that
     * actually point at an Observation.
     */
    static List<String> getSupportingInfoObservationIds(List<ServiceRequest> serviceRequests) {
        List<String> observationIds = new ArrayList<>();
        for (ServiceRequest serviceRequest : serviceRequests) {
            for (Reference supportingInfo : serviceRequest.getSupportingInfo()) {
                String resourceType = supportingInfo.getReferenceElement().getResourceType();
                String id = supportingInfo.getReferenceElement().getIdPart();
                if (!GenericValidator.isBlankOrNull(id) && ResourceType.Observation.name().equals(resourceType)) {
                    observationIds.add(id);
                }
            }
        }
        return observationIds;
    }

    private Optional<Condition> getConditionWithSameIdentifier(Condition condition, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Condition.class) //
                .where(Condition.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        condition.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Condition.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found condition with same identifier as " + condition.getIdElement().getIdPart());
                return Optional.of((Condition) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no condition with same identifier " + condition.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Practitioner> getProviderWithSameIdentifier(Practitioner provider, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Practitioner.class) //
                .where(Practitioner.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        provider.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Practitioner.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found provider with same identifier as " + provider.getIdElement().getIdPart());
                return Optional.of((Practitioner) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no provider with same identifier " + provider.getIdElement().getIdPart());
        return Optional.empty();
    }

    private List<QuestionnaireResponse> getQuestionnaireResponsesForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<QuestionnaireResponse> questionnaireResponses = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            Bundle searchBundle = fhirClient.search() //
                    .forResource(QuestionnaireResponse.class) //
                    .where(QuestionnaireResponse.BASED_ON
                            .hasId(ResourceType.ServiceRequest + "/" + serviceRequest.getIdElement().getIdPart()))
                    .returnBundle(Bundle.class).execute();
            for (BundleEntryComponent entry : searchBundle.getEntry()) {
                if (entry.hasResource()
                        && ResourceType.QuestionnaireResponse.equals(entry.getResource().getResourceType())) {
                    questionnaireResponses.add((QuestionnaireResponse) entry.getResource());
                }
            }
        }
        return questionnaireResponses;
    }

    private List<Specimen> getSpecimenForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<Specimen> specimens = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            for (Reference specimenReference : serviceRequest.getSpecimen()) {
                specimens.add(fhirClient.read().resource(Specimen.class)
                        .withId(specimenReference.getReferenceElement().getIdPart()).execute());
            }
        }
        return specimens;
    }

    private List<Practitioner> getRequestorsForServiceRequestsFromServer(IGenericClient fhirClient,
            List<ServiceRequest> remoteServiceRequests) {
        List<Practitioner> specimens = new ArrayList<>();
        for (ServiceRequest serviceRequest : remoteServiceRequests) {
            if (!GenericValidator.isBlankOrNull(serviceRequest.getRequester().getReferenceElement().getIdPart())
                    && serviceRequest.getRequester().getReference().contains(ResourceType.Practitioner.toString())) {
                Reference requesterReference = serviceRequest.getRequester();
                specimens.add(fhirClient.read().resource(Practitioner.class)
                        .withId(requesterReference.getReferenceElement().getIdPart()).execute());
            }
        }
        return specimens;
    }

    private Patient getForPatientFromServer(IGenericClient fhirClient, List<ServiceRequest> serviceRequests) {
        for (ServiceRequest serviceRequest : serviceRequests) {
            if (serviceRequest.getSubject() != null && serviceRequest.getSubject().getReference() != null) {
                return fhirClient.read().resource(Patient.class)
                        .withId(serviceRequest.getSubject().getReferenceElement().getIdPart()).execute();
            }
        }
        return null;
    }

    private Identifier createIdentifierToRemoteResource(IDomainResource remoteResource, String remoteStorePath) {
        Identifier identifier = new Identifier();
        identifier.setSystem(remoteStorePath);
        identifier.setType(new CodeableConcept()
                .addCoding(new Coding().setCode("externalId").setSystem(fhirConfig.getOeFhirSystem() + "/genIdType")));
        identifier.setValue(remoteResource.getIdElement().getIdPart());
        return identifier;
    }

    private Optional<Task> getTaskWithSameIdentifier(Task remoteTask, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(Task.class) //
                .where(Task.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remoteTask.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Task.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found task with same identifier as " + remoteTask.getIdElement().getIdPart());
                return Optional.of((Task) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no task with same identifier " + remoteTask.getIdElement().getIdPart());

        return Optional.empty();
    }

    private Optional<ServiceRequest> getServiceRequestWithSameIdentifier(ServiceRequest basedOn,
            String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);
        Bundle localBundle = localFhirClient.search() //
                .forResource(ServiceRequest.class) //
                .where(ServiceRequest.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        basedOn.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.ServiceRequest.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found serviceRequest with same identifier as " + basedOn.getIdElement().getIdPart());
                return Optional.of((ServiceRequest) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no serviceRequest with same identifier " + basedOn.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Patient> getPatientWithSameServiceIdentifier(Patient remotePatient, String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        Bundle localBundle = localFhirClient.search() //
                .forResource(Patient.class) //
                .where(Patient.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remotePatient.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Patient.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found patient with same identifier as " + remotePatient.getIdElement().getIdPart());
                return Optional.of((Patient) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no patient with same identifier " + remotePatient.getIdElement().getIdPart());
        return Optional.empty();
    }

    private Optional<Practitioner> getPractitionerWithSameServiceIdentifier(Practitioner remotePractitioner,
            String remoteStorePath) {
        IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirStorePath);

        Bundle localBundle = localFhirClient.search() //
                .forResource(Practitioner.class) //
                .where(Practitioner.IDENTIFIER.exactly().systemAndIdentifier(remoteStorePath,
                        remotePractitioner.getIdElement().getIdPart())) //
                .returnBundle(Bundle.class).execute();
        for (BundleEntryComponent entry : localBundle.getEntry()) {
            if (entry.hasResource() && ResourceType.Practitioner.equals(entry.getResource().getResourceType())) {
                LogEvent.logTrace(this.getClass().getSimpleName(), "",
                        "found Practitioner with same identifier as " + remotePractitioner.getIdElement().getIdPart());
                return Optional.of((Practitioner) localBundle.getEntryFirstRep().getResource());
            }
        }
        LogEvent.logTrace(this.getClass().getSimpleName(), "",
                "no Practitioner with same identifier " + remotePractitioner.getIdElement().getIdPart());
        return Optional.empty();
    }

    private List<ServiceRequest> getBasedOnServiceRequestsFromServer(IGenericClient fhirClient, Task remoteTask) {
        List<ServiceRequest> basedOn = new ArrayList<>();
        for (Reference basedOnElement : remoteTask.getBasedOn()) {
            basedOn.add(fhirClient.read().resource(ServiceRequest.class)
                    .withId(basedOnElement.getReferenceElement().getIdPart()).execute());
        }
        return basedOn;
    }

    private Patient getForPatientFromServer(IGenericClient fhirClient, Task remoteTask) {
        Patient forPatient = null;
        if (!(remoteTask.getFor() == null || remoteTask.getFor().getReference() == null)) {
            forPatient = fhirClient.read().resource(Patient.class)
                    .withId(remoteTask.getFor().getReferenceElement().getIdPart()).execute();
        }

        if (forPatient == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getForPatientFromServer",
                    "remoteTask doesn't reference a patient, or referenced patient returned null");
        }
        return forPatient;
    }

    private Location getTaskLocationFromServer(IGenericClient fhirClient, Task remoteTask) {
        Location taskLocation = null;
        if (!(remoteTask.getLocation() == null || remoteTask.getLocation().getReference() == null)) {
            taskLocation = fhirClient.read().resource(Location.class)
                    .withId(remoteTask.getLocation().getReferenceElement().getIdPart()).execute();
        }

        if (taskLocation == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getTaskLoctionFromServer",
                    "remoteTask doesn't reference a Location");
        }
        return taskLocation;
    }

    private Practitioner getPractitionerFromServer(IGenericClient fhirClient, Task remoteTask) {
        Practitioner practitioner = null;
        if (!GenericValidator.isBlankOrNull(remoteTask.getRequester().getReferenceElement().getIdPart())
                && remoteTask.getRequester().getReference().contains(ResourceType.Practitioner.toString())) {
            practitioner = fhirClient.read().resource(Practitioner.class)
                    .withId(remoteTask.getRequester().getReferenceElement().getIdPart()).execute();
        }
        if (practitioner == null) {
            if (!GenericValidator.isBlankOrNull(remoteTask.getOwner().getReferenceElement().getIdPart())
                    && remoteTask.getOwner().getReference().contains(ResourceType.Practitioner.toString())) {
                practitioner = fhirClient.read().resource(Practitioner.class)
                        .withId(remoteTask.getOwner().getReferenceElement().getIdPart()).execute();
            }
        }

        if (practitioner == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getForPractitionerFromServer",
                    "remoteTask doesn't reference a Practitioner, or referenced Practitioner returned null");
        }
        return practitioner;
    }

    // may be incomplete
    public class OriginalReferralObjects {
        public List<QuestionnaireResponse> questionnaireResponses;
        public Practitioner practitioner;
        public Task task;
        public List<ServiceRequest> serviceRequests;
        public List<Practitioner> requestors;
        public List<Specimen> specimens;
        public List<Condition> diagnoses;
        // Order-time context observations (specimen site, clinical history, ...)
        // carried on
        // ServiceRequest.supportingInfo by the ordering side (labonfhir).
        public List<Observation> observations;
        public Patient patient;
        public Location location;
    }

    public class ReferralResultsImportObjects {
        public OriginalReferralObjects originalReferralObjects = new OriginalReferralObjects();
        public ServiceRequest serviceRequest;
        public DiagnosticReport diagnosticReport;
        public List<Observation> observations = new ArrayList<>();
    }
}
