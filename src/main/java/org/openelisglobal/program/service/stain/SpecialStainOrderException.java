package org.openelisglobal.program.service.stain;

/**
 * A special stain could not be ordered, cancelled or started; the code is
 * translated by the UI.
 */
public class SpecialStainOrderException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public enum Code {
        /** OpenMRS REST connection or orderer provider not configured. */
        NOT_CONFIGURED,
        /** OpenMRS has no order with the case's referring id. */
        ORDER_NOT_FOUND,
        /** OpenMRS could not be reached or rejected the call. */
        OPENMRS_UNAVAILABLE,
        /** At least one requested stain is not paid yet. */
        NOT_PAID,
        /** Paid stains cannot be cancelled here. */
        ALREADY_PAID,
        /** Billing gave no answer, so a payment cannot be ruled out. */
        PAYMENT_UNKNOWN,
        /** The case cannot be signed out while an unpaid stain is open. */
        UNPAID_STAIN_OPEN,
        /** The stain is already being cut or stained. */
        IN_PROGRESS, NOT_FOUND,
        /**
         * The stain already has an open request on the case, so it would be billed
         * twice.
         */
        ALREADY_REQUESTED
    }

    private final Code code;

    public SpecialStainOrderException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
