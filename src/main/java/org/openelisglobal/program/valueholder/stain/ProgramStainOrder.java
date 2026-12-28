package org.openelisglobal.program.valueholder.stain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.sql.Timestamp;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.dataexchange.openmrs.OpenMrsPaymentStatus;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.valueholder.SystemUser;

/**
 * The OpenMRS order that bills one special stain on a program case. Its uuid is
 * generated up front, so a retry never bills the patient twice.
 */
@Entity
@Table(name = "program_stain_order")
public class ProgramStainOrder extends BaseObject<Integer> {

    /** Whether the order reached OpenMRS. */
    public enum Status {
        PENDING, SENT, FAILED, CANCELLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "program_stain_order_generator")
    @SequenceGenerator(name = "program_stain_order_generator", sequenceName = "program_stain_order_seq", allocationSize = 1)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "sample_id", referencedColumnName = "id")
    private Sample sample;

    @Column(name = "stain_name")
    private String stainName;

    @Column(name = "order_uuid")
    private String orderUuid;

    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private Status status;

    @Column(name = "failure_reason")
    private String failureReason;

    /** Last status read from OpenMRS billing; null until first checked. */
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status")
    private OpenMrsPaymentStatus paymentStatus;

    @ManyToOne
    @JoinColumn(name = "requested_by", referencedColumnName = "id")
    private SystemUser requestedBy;

    @Column(name = "requested_at")
    private Timestamp requestedAt;

    /**
     * Set when a cancel voided the OpenMRS order; until then the order is checked
     * again, because OpenMRS can bring a just-voided order back.
     */
    @Column(name = "cancel_check_until")
    private Timestamp cancelCheckUntil;

    @Override
    public Integer getId() {
        return id;
    }

    @Override
    public void setId(Integer id) {
        this.id = id;
    }

    public Sample getSample() {
        return sample;
    }

    public void setSample(Sample sample) {
        this.sample = sample;
    }

    public String getStainName() {
        return stainName;
    }

    public void setStainName(String stainName) {
        this.stainName = stainName;
    }

    public String getOrderUuid() {
        return orderUuid;
    }

    public void setOrderUuid(String orderUuid) {
        this.orderUuid = orderUuid;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public OpenMrsPaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(OpenMrsPaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public SystemUser getRequestedBy() {
        return requestedBy;
    }

    public void setRequestedBy(SystemUser requestedBy) {
        this.requestedBy = requestedBy;
    }

    public Timestamp getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(Timestamp requestedAt) {
        this.requestedAt = requestedAt;
    }

    public Timestamp getCancelCheckUntil() {
        return cancelCheckUntil;
    }

    public void setCancelCheckUntil(Timestamp cancelCheckUntil) {
        this.cancelCheckUntil = cancelCheckUntil;
    }
}
