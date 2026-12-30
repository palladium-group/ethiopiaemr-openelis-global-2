package org.openelisglobal.program.controller.pathology;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.dataexchange.openmrs.OpenMrsPaymentStatus;
import org.openelisglobal.program.bean.PathologyDashBoardCount;
import org.openelisglobal.program.bean.PathologyPathologistOption;
import org.openelisglobal.program.service.PathologyDisplayService;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.service.stain.SpecialStainOrderException;
import org.openelisglobal.program.service.stain.SpecialStainOrderService;
import org.openelisglobal.program.valueholder.pathology.PathologyCaseViewDisplayItem;
import org.openelisglobal.program.valueholder.pathology.PathologyDisplayItem;
import org.openelisglobal.program.valueholder.pathology.PathologySample.PathologyStatus;
import org.openelisglobal.program.valueholder.pathology.PathologySlide;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PathologyController extends BaseRestController {

    private static final String ROLE_PATHOLOGIST = "Pathologist";

    @Autowired
    private SpecialStainOrderService specialStainOrderService;
    @Autowired
    private PathologySampleService pathologySampleService;
    @Autowired
    private PathologyDisplayService pathologyDisplayService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private UserRoleService userRoleService;

    @GetMapping(value = "/rest/pathology/dashboard", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public List<PathologyDisplayItem> getFilteredPathologyEntries(
            @RequestParam(value = "searchTerm", required = false) String searchTerm,
            @RequestParam(value = "unassigned", required = false, defaultValue = "false") boolean unassigned,
            @RequestParam(value = "statuses", required = false) PathologyStatus... statuses) {
        // Unassigned = no pathologist (not merely RECEIVED status). Assignment does not
        // change status.
        if (unassigned) {
            return pathologySampleService.searchUnassigned(searchTerm).stream()
                    .map(e -> pathologyDisplayService.convertToDisplayItem(e.getId())).collect(Collectors.toList());
        }
        if (statuses == null || statuses.length == 0) {
            return List.of();
        }
        return pathologySampleService.searchWithStatusAndTerm(Arrays.asList(statuses), searchTerm).stream()
                .map(e -> pathologyDisplayService.convertToDisplayItem(e.getId())).collect(Collectors.toList());
    }

    @GetMapping(value = "/rest/pathology/dashboard/count", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<PathologyDashBoardCount> getFilteredPathologyEntries() {
        PathologyDashBoardCount count = new PathologyDashBoardCount();
        count.setUnassigned(pathologySampleService.getCountUnassigned());
        count.setInProgress(pathologySampleService.getCountWithStatus(
                Arrays.asList(PathologyStatus.GROSSING, PathologyStatus.CUTTING, PathologyStatus.PROCESSING,
                        PathologyStatus.EMBEDDING, PathologyStatus.SLICING, PathologyStatus.STAINING)));
        count.setAwaitingReview(
                pathologySampleService.getCountWithStatus(Arrays.asList(PathologyStatus.READY_PATHOLOGIST)));
        count.setAdditionalRequests(
                pathologySampleService.getCountWithStatus(Arrays.asList(PathologyStatus.ADDITIONAL_REQUEST)));

        Timestamp currentTimestamp = new Timestamp(System.currentTimeMillis());
        Instant weekAgoInstant = Instant.now().minus(7, ChronoUnit.DAYS);
        Timestamp weekAgoTimestamp = Timestamp.from(weekAgoInstant);

        count.setComplete(pathologySampleService.getCountWithStatusBetweenDates(
                Arrays.asList(PathologyStatus.COMPLETED), weekAgoTimestamp, currentTimestamp));
        return ResponseEntity.ok(count);
    }

    /**
     * Pathologists available for Reception assignment, each with open caseload
     * count.
     */
    @GetMapping(value = "/rest/pathology/pathologists", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public List<PathologyPathologistOption> getPathologistsWithCaseload() {
        List<SystemUser> users = systemUserService.getAllSystemUsers();
        return users.stream().filter(u -> userRoleService.userInRole(u.getId(), ROLE_PATHOLOGIST)).map(u -> {
            Long caseload = pathologySampleService.getOpenCaseloadForPathologist(u.getId());
            return new PathologyPathologistOption(u.getId(), u.getDisplayName(), caseload == null ? 0L : caseload);
        }).collect(Collectors.toList());
    }

    @PostMapping(value = "/rest/pathology/assignTechnician", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> assignTechnician(@RequestParam(value = "pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        pathologySampleService.assignTechnician(pathologySampleId, systemUserService.get(currentUserId), currentUserId);
        return ResponseEntity.ok("ok");
    }

    /**
     * Assign a pathologist to a case. When {@code pathologistId} is omitted,
     * assigns the current user (legacy self-claim). Reception passes an explicit
     * pathologistId from the dashboard dropdown.
     */
    @PostMapping(value = "/rest/pathology/assignPathologist", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> assignPathologist(
            @RequestParam(value = "pathologySampleId") Integer pathologySampleId,
            @RequestParam(value = "pathologistId", required = false) String pathologistId, HttpServletRequest request) {
        String currentUserId = getSysUserId(request);
        String assigneeId = (pathologistId != null && !pathologistId.isBlank()) ? pathologistId : currentUserId;
        SystemUser pathologist = systemUserService.get(assigneeId);
        if (pathologist == null) {
            return ResponseEntity.badRequest().body("unknown pathologist");
        }
        pathologySampleService.assignPathologist(pathologySampleId, pathologist, currentUserId);
        return ResponseEntity.ok("ok");
    }

    /**
     * Collection Step 3: mark specimen physically received (collectionDate) and
     * move RECEIVED → GROSSING.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/confirmReceived", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public PathologyCaseViewDisplayItem confirmReceived(@PathVariable("pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        OpenMrsPaymentStatus paymentStatus = pathologySampleService.confirmReceived(pathologySampleId,
                getSysUserId(request));
        return caseViewWithPaymentStatus(pathologySampleId, paymentStatus);
    }

    /**
     * Collected case held in AWAITING_PAYMENT: re-check OpenMRS payment and move to
     * GROSSING when paid or exempted.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/checkPayment", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public PathologyCaseViewDisplayItem checkPayment(@PathVariable("pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        OpenMrsPaymentStatus paymentStatus = pathologySampleService.checkPayment(pathologySampleId,
                getSysUserId(request));
        return caseViewWithPaymentStatus(pathologySampleId, paymentStatus);
    }

    private PathologyCaseViewDisplayItem caseViewWithPaymentStatus(Integer pathologySampleId,
            OpenMrsPaymentStatus paymentStatus) {
        PathologyCaseViewDisplayItem caseView = pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId);
        caseView.setPaymentStatus(paymentStatus == null ? null : paymentStatus.name());
        return caseView;
    }

    /**
     * Grossing Step 4: save macroscopic description + cassettes and move GROSSING →
     * PROCESSING.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/sendToProcessing", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> sendToProcessing(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        try {
            pathologySampleService.sendToProcessing(pathologySampleId, form.getGrossExam(), form.getBlocks(),
                    getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * Processing Step 5: mark tissue processing complete and move PROCESSING →
     * EMBEDDING.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/markProcessingComplete", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> markProcessingComplete(@PathVariable("pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        try {
            pathologySampleService.markProcessingComplete(pathologySampleId, getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * Embedding Step 6: mark one cassette embedded; when all are done, moves
     * EMBEDDING → SLICING.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/blocks/{blockId}/markEmbedded", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> markBlockEmbedded(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("blockId") Integer blockId, HttpServletRequest request) {
        try {
            pathologySampleService.markBlockEmbedded(pathologySampleId, blockId, getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * Microtomy Step 7: cut (create) the next slide for a block. Optional
     * {@code stainType} labels the slide for special-stain rounds (defaults to
     * H&E); optional {@code slideRole} marks a positive/negative stain control
     * (defaults to the patient tissue slide).
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/blocks/{blockId}/cutSlide", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> cutSlide(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("blockId") Integer blockId,
            @RequestParam(value = "stainType", required = false) String stainType,
            @RequestParam(value = "slideRole", required = false) String slideRole, HttpServletRequest request) {
        PathologySlide.SlideRole role = PathologySlide.SlideRole.PATIENT;
        if (slideRole != null && !slideRole.isBlank()) {
            try {
                role = PathologySlide.SlideRole.valueOf(slideRole);
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body("unknown slideRole: " + slideRole);
            }
        }
        try {
            pathologySampleService.cutSlide(pathologySampleId, blockId,
                    (stainType == null || stainType.isBlank()) ? null : stainType, role, getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * Microtomy Step 7: confirm a slide; when all planned slides are confirmed,
     * moves SLICING → STAINING.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/slides/{slideId}/confirm", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> confirmSlide(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("slideId") Integer slideId, HttpServletRequest request) {
        try {
            pathologySampleService.confirmSlide(pathologySampleId, slideId, getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * Staining Step 8: mark a slide stained; when all Microtomy slides are stained,
     * moves STAINING → READY_PATHOLOGIST.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/slides/{slideId}/markStained", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> markSlideStained(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("slideId") Integer slideId, HttpServletRequest request) {
        try {
            pathologySampleService.markSlideStained(pathologySampleId, slideId, getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * The read: save microscopy + conclusions without releasing (does not rewrite
     * blocks/slides).
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/saveReadDraft", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> saveReadDraft(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        try {
            pathologySampleService.saveReadDraft(pathologySampleId, form.getMicroscopyExam(), form.getConclusionText(),
                    form.getConclusions(), getSysUserId(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * The read / sign-out: save findings and finalize (COMPLETED + results/FHIR)
     * without rewriting blocks/slides.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/signOut", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> signOut(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        try {
            pathologySampleService.signOut(pathologySampleId, form.getMicroscopyExam(), form.getConclusionText(),
                    form.getConclusions(), getSysUserId(request));
        } catch (SpecialStainOrderException e) {
            return specialStainError(e);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    /**
     * The read: pathologist requests one or more special stains. Closes the current
     * read round and moves the same case to ADDITIONAL_REQUEST (same accession — no
     * new case is created).
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/requestSpecialStain", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> requestSpecialStain(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        return specialStainAction(pathologySampleId, sample -> {
            specialStainOrderService.requireReady(sample);
            pathologySampleService.requestSpecialStains(pathologySampleId, form.getMicroscopyExam(),
                    form.getConclusionText(), form.getConclusions(), form.getSpecialStains(), getSysUserId(request));
            // After the request is committed, so a failed OpenMRS call can be retried.
            specialStainOrderService.sendPending(sample, getSysUserId(request));
        });
    }

    /** Re-reads from OpenMRS billing whether the requested stains are paid. */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/specialStains/checkPayment", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> checkSpecialStainPayment(@PathVariable("pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        return specialStainAction(pathologySampleId,
                sample -> specialStainOrderService.checkPayments(sample, getSysUserId(request)));
    }

    /** Sends again a stain order that OpenMRS did not accept. */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/specialStains/{stainOrderId}/retry", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> retrySpecialStain(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("stainOrderId") Integer stainOrderId, HttpServletRequest request) {
        return specialStainAction(pathologySampleId,
                sample -> specialStainOrderService.retry(stainOrderId, sample, getSysUserId(request)));
    }

    /** Withdraws a stain the patient never paid for. */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/specialStains/{stainOrderId}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> cancelSpecialStain(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @PathVariable("stainOrderId") Integer stainOrderId, HttpServletRequest request) {
        return specialStainAction(pathologySampleId, sample -> pathologySampleService
                .cancelSpecialStain(pathologySampleId, stainOrderId, getSysUserId(request)));
    }

    private ResponseEntity<?> specialStainAction(Integer pathologySampleId, Consumer<Sample> action) {
        try {
            action.accept(pathologySampleService.get(pathologySampleId).getSample());
        } catch (SpecialStainOrderException e) {
            return specialStainError(e);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
        return ResponseEntity.ok(pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId));
    }

    private static ResponseEntity<?> specialStainError(SpecialStainOrderException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("code", e.getCode().name(), "message", String.valueOf(e.getMessage())));
    }

    /**
     * Tech picks up a special-stain request: moves ADDITIONAL_REQUEST → SLICING so
     * a new section can be cut from the existing block and stained.
     */
    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}/startSpecialStain", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> startSpecialStain(@PathVariable("pathologySampleId") Integer pathologySampleId,
            HttpServletRequest request) {
        return specialStainAction(pathologySampleId,
                sample -> pathologySampleService.startSpecialStain(pathologySampleId, getSysUserId(request)));
    }

    @GetMapping(value = "/rest/pathology/caseView/{pathologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public PathologyCaseViewDisplayItem getFilteredPathologyEntries(
            @PathVariable("pathologySampleId") Integer pathologySampleId) {
        return pathologyDisplayService.convertToCaseDisplayItem(pathologySampleId);
    }

    @PostMapping(value = "/rest/pathology/caseView/{pathologySampleId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<?> getFilteredPathologyEntries(@PathVariable("pathologySampleId") Integer pathologySampleId,
            @RequestBody PathologySampleForm form, HttpServletRequest request) {
        form.setSystemUserId(this.getSysUserId(request));
        try {
            pathologySampleService.updateWithFormValues(pathologySampleId, form);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }

        return ResponseEntity.ok(form);
    }
}
