package org.openelisglobal.program.valueholder.stain;

/** Billing state of one special stain, as shown on the case page. */
public class ProgramStainOrderDisplayItem {

    private final Integer id;
    private final String stainName;
    private final String status;
    private final String failureReason;
    private final String paymentStatus;

    public ProgramStainOrderDisplayItem(ProgramStainOrder order) {
        this.id = order.getId();
        this.stainName = order.getStainName();
        this.status = order.getStatus() == null ? null : order.getStatus().name();
        this.failureReason = order.getFailureReason();
        this.paymentStatus = order.getPaymentStatus() == null ? null : order.getPaymentStatus().name();
    }

    public Integer getId() {
        return id;
    }

    public String getStainName() {
        return stainName;
    }

    public String getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getPaymentStatus() {
        return paymentStatus;
    }
}
