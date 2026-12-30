package org.openelisglobal.program.valueholder.pathology;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.Date;
import java.util.List;
import org.hl7.fhir.r4.model.Questionnaire;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.program.valueholder.pathology.PathologyRequest.RequestStatus;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrderDisplayItem;

public class PathologyCaseViewDisplayItem extends PathologyDisplayItem {

    private String age;

    private String sex;

    private String referringFacility;

    private String department;

    /**
     * OpenMRS payment status from the last payment check (collection or check
     * payment); null when no check was made in this request.
     */
    private String paymentStatus;

    /**
     * When the specimen was physically collected / confirmed received (null until
     * Collection).
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ")
    private Date collectionDate;

    /**
     * Approximate assignment time for Collection summary —
     * PathologySample.lastupdated when a pathologist is assigned (no dedicated
     * assignment timestamp yet).
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ")
    private Date assignedAt;

    /** When tissue processing started (Grossing → PROCESSING). */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ")
    private Date processingStartedAt;

    /**
     * Estimated processing complete (started + fixed duration). Null if not
     * started.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ")
    private Date processingEstimatedComplete;

    private Questionnaire programQuestionnaire;

    private QuestionnaireResponse programQuestionnaireResponse;

    private String assignedTechnicianId;

    private String assignedPathologistId;

    private List<PathologyBlock> blocks;

    private List<PathologySlide> slides;

    private List<IdValuePair> techniques;

    private List<RequestDisplayBean> requests;

    /** Billing state of the special stains requested on this case. */
    private List<ProgramStainOrderDisplayItem> specialStainOrders;

    private List<IdValuePair> conclusions;

    private String conclusionText;

    private String grossExam;

    private String microscopyExam;

    private List<PathologyReport> reports;

    /**
     * Append-only pathologist read rounds, oldest first (round 1 = biopsy/H&E
     * read).
     */
    private List<ReadRoundBean> reads;

    public List<ProgramStainOrderDisplayItem> getSpecialStainOrders() {
        return specialStainOrders;
    }

    public void setSpecialStainOrders(List<ProgramStainOrderDisplayItem> specialStainOrders) {
        this.specialStainOrders = specialStainOrders;
    }

    public String getAge() {
        return age;
    }

    public void setAge(String age) {
        this.age = age;
    }

    public String getSex() {
        return sex;
    }

    public void setSex(String sex) {
        this.sex = sex;
    }

    public String getReferringFacility() {
        return referringFacility;
    }

    public void setReferringFacility(String referringFacility) {
        this.referringFacility = referringFacility;
    }

    public Questionnaire getProgramQuestionnaire() {
        return programQuestionnaire;
    }

    public void setProgramQuestionnaire(Questionnaire programQuestionnaire) {
        this.programQuestionnaire = programQuestionnaire;
    }

    public QuestionnaireResponse getProgramQuestionnaireResponse() {
        return programQuestionnaireResponse;
    }

    public void setProgramQuestionnaireResponse(QuestionnaireResponse programQuestionnaireResponse) {
        this.programQuestionnaireResponse = programQuestionnaireResponse;
    }

    public List<PathologyBlock> getBlocks() {
        return blocks;
    }

    public void setBlocks(List<PathologyBlock> blocks) {
        this.blocks = blocks;
    }

    public List<PathologySlide> getSlides() {
        return slides;
    }

    public void setSlides(List<PathologySlide> slides) {
        this.slides = slides;
    }

    public List<IdValuePair> getConclusions() {
        return conclusions;
    }

    public void setConclusions(List<IdValuePair> conclusions) {
        this.conclusions = conclusions;
    }

    public List<IdValuePair> getTechniques() {
        return techniques;
    }

    public void setTechniques(List<IdValuePair> techniques) {
        this.techniques = techniques;
    }

    public String getGrossExam() {
        return grossExam;
    }

    public void setGrossExam(String grossExam) {
        this.grossExam = grossExam;
    }

    public String getMicroscopyExam() {
        return microscopyExam;
    }

    public void setMicroscopyExam(String microscopyExam) {
        this.microscopyExam = microscopyExam;
    }

    public String getConclusionText() {
        return conclusionText;
    }

    public void setConclusionText(String conclusionText) {
        this.conclusionText = conclusionText;
    }

    public List<RequestDisplayBean> getRequests() {
        return requests;
    }

    public void setRequests(List<RequestDisplayBean> requests) {
        this.requests = requests;
    }

    public String getAssignedTechnicianId() {
        return assignedTechnicianId;
    }

    public void setAssignedTechnicianId(String assignedTechnicianId) {
        this.assignedTechnicianId = assignedTechnicianId;
    }

    public String getAssignedPathologistId() {
        return assignedPathologistId;
    }

    public void setAssignedPathologistId(String assignedPathologistId) {
        this.assignedPathologistId = assignedPathologistId;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public Date getCollectionDate() {
        return collectionDate;
    }

    public void setCollectionDate(Date collectionDate) {
        this.collectionDate = collectionDate;
    }

    public Date getAssignedAt() {
        return assignedAt;
    }

    public void setAssignedAt(Date assignedAt) {
        this.assignedAt = assignedAt;
    }

    public Date getProcessingStartedAt() {
        return processingStartedAt;
    }

    public void setProcessingStartedAt(Date processingStartedAt) {
        this.processingStartedAt = processingStartedAt;
    }

    public Date getProcessingEstimatedComplete() {
        return processingEstimatedComplete;
    }

    public void setProcessingEstimatedComplete(Date processingEstimatedComplete) {
        this.processingEstimatedComplete = processingEstimatedComplete;
    }

    public List<PathologyReport> getReports() {
        return reports;
    }

    public void setReports(List<PathologyReport> reports) {
        this.reports = reports;
    }

    public List<ReadRoundBean> getReads() {
        return reads;
    }

    public void setReads(List<ReadRoundBean> reads) {
        this.reads = reads;
    }

    /**
     * One pathologist read round for the case-page timeline (see
     * {@link PathologyRead}).
     */
    public static class ReadRoundBean {
        private Integer roundNumber;
        private String microscopyExam;
        private String conclusionText;
        private List<String> conclusions;
        private Boolean finalized;
        private String reviewedBy;

        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSZ")
        private Date reviewedAt;

        public Integer getRoundNumber() {
            return roundNumber;
        }

        public void setRoundNumber(Integer roundNumber) {
            this.roundNumber = roundNumber;
        }

        public String getMicroscopyExam() {
            return microscopyExam;
        }

        public void setMicroscopyExam(String microscopyExam) {
            this.microscopyExam = microscopyExam;
        }

        public String getConclusionText() {
            return conclusionText;
        }

        public void setConclusionText(String conclusionText) {
            this.conclusionText = conclusionText;
        }

        public List<String> getConclusions() {
            return conclusions;
        }

        public void setConclusions(List<String> conclusions) {
            this.conclusions = conclusions;
        }

        public Boolean getFinalized() {
            return finalized;
        }

        public void setFinalized(Boolean finalized) {
            this.finalized = finalized;
        }

        public String getReviewedBy() {
            return reviewedBy;
        }

        public void setReviewedBy(String reviewedBy) {
            this.reviewedBy = reviewedBy;
        }

        public Date getReviewedAt() {
            return reviewedAt;
        }

        public void setReviewedAt(Date reviewedAt) {
            this.reviewedAt = reviewedAt;
        }
    }

    public static class RequestDisplayBean extends IdValuePair {

        public RequestDisplayBean(String id, String value) {
            super(id, value);
        }

        public RequestDisplayBean(String id, String value, RequestStatus status) {
            super(id, value);
            this.status = status;
        }

        private RequestStatus status;

        public RequestStatus getStatus() {
            return status;
        }

        public void setStatus(RequestStatus status) {
            this.status = status;
        }
    }

    public String getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(String paymentStatus) {
        this.paymentStatus = paymentStatus;
    }
}
