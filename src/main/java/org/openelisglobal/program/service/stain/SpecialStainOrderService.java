package org.openelisglobal.program.service.stain;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.openmrs.OpenMrsPaymentStatus;
import org.openelisglobal.dataexchange.openmrs.rest.OpenMrsRestClient;
import org.openelisglobal.dataexchange.openmrs.rest.OpenMrsRestException;
import org.openelisglobal.dataexchange.openmrs.service.OpenMrsPaymentVerificationService;
import org.openelisglobal.program.service.ProgramPaymentGateService;
import org.openelisglobal.program.service.stain.SpecialStainOrderException.Code;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder.Status;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrderDisplayItem;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Bills special stains requested in OpenELIS: each stain becomes one OpenMRS
 * test order on the encounter of the case's original order, which OpenMRS
 * billing charges like any other order. Using the original encounter means the
 * patient needs no active visit when the pathologist asks for the stain.
 *
 * Not {@code @Transactional}: rows are committed before OpenMRS is called, so a
 * failed call never loses the request and a retry reuses the same order uuid.
 */
@Service
public class SpecialStainOrderService {

    /**
     * Records changed by the background check are attributed to the system user.
     */
    private static final String SYSTEM_USER_ID = "1";

    /**
     * The official stains and their order concepts in the EthiopiaEMR content. Each
     * concept has its own billable service, so the bill line names the stain.
     */
    static final Map<String, String> DEFAULT_STAIN_CONCEPTS = Map.ofEntries(
            Map.entry("Alcian Blue", "c6000001-6666-4a2b-8c3d-0e1f2a3b4c01"),
            Map.entry("Alcian Blue PAS", "c6000002-6666-4a2b-8c3d-0e1f2a3b4c02"),
            Map.entry("Brown Brenn", "c6000003-6666-4a2b-8c3d-0e1f2a3b4c03"),
            Map.entry("Congo Red", "c6000004-6666-4a2b-8c3d-0e1f2a3b4c04"),
            Map.entry("Giemsa", "c6000005-6666-4a2b-8c3d-0e1f2a3b4c05"),
            Map.entry("Grocott's Methenamine Silver", "c6000006-6666-4a2b-8c3d-0e1f2a3b4c06"),
            Map.entry("Iron Prussian Blue", "c6000007-6666-4a2b-8c3d-0e1f2a3b4c07"),
            Map.entry("Masson's Trichrome", "c6000008-6666-4a2b-8c3d-0e1f2a3b4c08"),
            Map.entry("Melanin Bleach", "c6000009-6666-4a2b-8c3d-0e1f2a3b4c09"),
            Map.entry("Mucicarmine", "c6000010-6666-4a2b-8c3d-0e1f2a3b4c10"),
            Map.entry("PAS", "c6000011-6666-4a2b-8c3d-0e1f2a3b4c11"),
            Map.entry("Reticulin", "c6000012-6666-4a2b-8c3d-0e1f2a3b4c12"),
            Map.entry("Silver Stain", "c6000013-6666-4a2b-8c3d-0e1f2a3b4c13"),
            Map.entry("Toluidine Blue", "c6000014-6666-4a2b-8c3d-0e1f2a3b4c14"),
            Map.entry("Van Gieson Elastica", "c6000015-6666-4a2b-8c3d-0e1f2a3b4c15"),
            Map.entry("Van Gieson", "c6000016-6666-4a2b-8c3d-0e1f2a3b4c16"),
            Map.entry("Ziehl-Neelsen AFB", "c6000017-6666-4a2b-8c3d-0e1f2a3b4c17"));

    @Autowired
    private OpenMrsRestClient openMrsRestClient;
    @Autowired
    private ProgramStainOrderService stainOrderService;
    @Autowired
    private ProgramPaymentGateService paymentGateService;
    @Autowired
    private OpenMrsPaymentVerificationService paymentVerificationService;
    @Autowired
    private SystemUserService systemUserService;
    @Autowired
    private ConfigurationProperties configurationProperties;

    @Value("${org.openelisglobal.openmrs.supply.ordererProviderUuid:}")
    private String ordererProviderUuid;

    @Value("${org.openelisglobal.openmrs.supply.careSettingUuid:6f0c9a92-6f24-11e3-af88-005056821db0}")
    private String careSettingUuid;

    @Value("${org.openelisglobal.openmrs.specialStain.conceptUuid:b1a7f0c5-9d34-4e51-8a26-1c2d3e4f5a63}")
    private String conceptUuid;

    /**
     * Extra or different stain concepts, as {@code Stain name=concept uuid} entries
     * separated by semicolons. They take precedence over the defaults.
     */
    @Value("${org.openelisglobal.openmrs.specialStain.conceptUuids:}")
    private String stainConceptUuids;

    /**
     * How long a cancelled order keeps being checked. OpenMRS's lab sync runs every
     * 30 seconds, so a few minutes covers the time it can still bring the order
     * back.
     */
    @Value("${org.openelisglobal.openmrs.specialStain.cancelCheckMinutes:5}")
    private int cancelCheckMinutes;

    /**
     * Stains are billed only where the pathology payment gate is on, so they are
     * paid like the case itself. Cases entered in OpenELIS have no OpenMRS order,
     * so nothing to bill against.
     */
    public boolean appliesTo(Sample sample) {
        return configurationProperties.isPropertyValueEqual(Property.PATHOLOGY_PAYMENT_GATE_ENABLED, "true")
                && sample != null && !GenericValidator.isBlankOrNull(sample.getReferringId());
    }

    /** Fails before the case is changed when its stains could not be ordered. */
    public void requireReady(Sample sample) {
        if (appliesTo(sample)) {
            resolveContext(sample);
        }
    }

    /** Records the stains to bill; joins the caller's transaction. */
    public void prepare(Sample sample, List<String> stainNames, String sysUserId) {
        if (!appliesTo(sample)) {
            return;
        }
        for (String stainName : stainNames) {
            ProgramStainOrder order = new ProgramStainOrder();
            order.setSample(sample);
            order.setStainName(stainName);
            order.setOrderUuid(UUID.randomUUID().toString());
            order.setStatus(Status.PENDING);
            order.setRequestedBy(systemUserService.get(sysUserId));
            order.setRequestedAt(new Timestamp(System.currentTimeMillis()));
            order.setSysUserId(sysUserId);
            stainOrderService.save(order);
        }
    }

    /** Sends every stain of the case that was never tried. */
    public void sendPending(Sample sample, String sysUserId) {
        for (ProgramStainOrder order : stainOrderService.getBySampleId(sample.getId())) {
            if (order.getStatus() == Status.PENDING) {
                send(order, sysUserId);
            }
        }
    }

    public void retry(Integer orderId, Sample sample, String sysUserId) {
        ProgramStainOrder order = find(orderId, sample);
        if (order.getStatus() == Status.PENDING || order.getStatus() == Status.FAILED) {
            send(order, sysUserId);
        }
    }

    /**
     * Withdraws a stain that was never paid by voiding its OpenMRS order, which
     * also removes it from the bill.
     */
    public ProgramStainOrder cancel(Integer orderId, Sample sample, String sysUserId) {
        ProgramStainOrder order = find(orderId, sample);
        if (order.getStatus() == Status.CANCELLED) {
            return order;
        }
        JsonNode existing = call(() -> openMrsRestClient.get(orderPath(order.getOrderUuid())));
        if (existing != null && !existing.path("voided").asBoolean(false)) {
            requireNeverPaid(order);
            call(() -> {
                voidInOpenMrs(order);
                return null;
            });
        }
        order.setStatus(Status.CANCELLED);
        order.setFailureReason(null);
        order.setCancelCheckUntil(existing == null ? null : checkUntil());
        order.setSysUserId(sysUserId);
        return stainOrderService.update(order);
    }

    /**
     * Voids again every cancelled order that OpenMRS brought back. Its lab sync
     * saves the whole order it read, so a sync that read the order just before the
     * cancel puts it back as active when it saves just after. The bill line stays
     * removed, so only the order needs voiding again.
     */
    public void recheckCancelled() {
        if (!openMrsRestClient.isConfigured()) {
            return;
        }
        for (ProgramStainOrder order : stainOrderService.getCancelledAwaitingCheck()) {
            try {
                recheck(order);
            } catch (OpenMrsRestException e) {
                // Checked again on the next run.
                LogEvent.logWarn(this.getClass().getSimpleName(), "recheckCancelled",
                        "Could not check cancelled special stain order " + order.getOrderUuid() + ": "
                                + e.getMessage());
            }
        }
    }

    private void recheck(ProgramStainOrder order) {
        JsonNode existing = openMrsRestClient.get(orderPath(order.getOrderUuid()));
        if (existing != null && !existing.path("voided").asBoolean(false)) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "recheck", "Cancelled special stain order "
                    + order.getOrderUuid() + " was active again in OpenMRS; voiding it");
            voidInOpenMrs(order);
            order.setCancelCheckUntil(checkUntil());
        } else if (order.getCancelCheckUntil().getTime() <= System.currentTimeMillis()) {
            order.setCancelCheckUntil(null);
        } else {
            return;
        }
        order.setSysUserId(SYSTEM_USER_ID);
        stainOrderService.update(order);
    }

    private void voidInOpenMrs(ProgramStainOrder order) {
        openMrsRestClient.delete(
                "order/" + encode(order.getOrderUuid()) + "?reason=" + encode("Special stain cancelled in OpenELIS"));
    }

    private Timestamp checkUntil() {
        return new Timestamp(System.currentTimeMillis() + cancelCheckMinutes * 60_000L);
    }

    /**
     * Re-reads payment for every stain not known to be paid. True when all stains
     * of the case may be worked on.
     */
    public boolean checkPayments(Sample sample, String sysUserId) {
        boolean clear = true;
        for (ProgramStainOrder order : stainOrderService.getBySampleId(sample.getId())) {
            if (order.getStatus() == Status.CANCELLED || isPaid(order)) {
                continue;
            }
            if (order.getStatus() != Status.SENT) {
                // Not in OpenMRS yet, so not billed: it must be sent again or cancelled,
                // whether or not payment is enforced.
                clear = false;
                continue;
            }
            OpenMrsPaymentStatus status = paymentGateService.checkOrderPayment(order.getOrderUuid());
            if (status != order.getPaymentStatus()) {
                order.setPaymentStatus(status);
                order.setSysUserId(sysUserId);
                stainOrderService.update(order);
            }
            clear = clear && ProgramPaymentGateService.allowsProceed(status);
        }
        return clear;
    }

    public List<ProgramStainOrderDisplayItem> listForSample(Sample sample) {
        return stainOrderService.getBySampleId(sample.getId()).stream().map(ProgramStainOrderDisplayItem::new)
                .collect(Collectors.toList());
    }

    /**
     * True for an order this service created, which is not a case of its own when
     * it comes back as a FHIR Task.
     */
    public boolean isStainOrder(String orderUuid) {
        return !GenericValidator.isBlankOrNull(orderUuid) && stainOrderService.existsByOrderUuid(orderUuid);
    }

    private void send(ProgramStainOrder order, String sysUserId) {
        try {
            // The answer to an earlier attempt may have been lost: OpenMRS rejects a
            // second order with the same uuid.
            if (openMrsRestClient.get(orderPath(order.getOrderUuid())) == null) {
                openMrsRestClient.post("order", orderPayload(order, resolveContext(order.getSample())));
            }
            order.setStatus(Status.SENT);
            order.setFailureReason(null);
        } catch (OpenMrsRestException | SpecialStainOrderException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "send",
                    "Special stain order " + order.getOrderUuid() + " not accepted by OpenMRS: " + e.getMessage());
            order.setStatus(Status.FAILED);
            order.setFailureReason(e.getMessage());
        }
        order.setSysUserId(sysUserId);
        stainOrderService.update(order);
    }

    private Map<String, Object> orderPayload(ProgramStainOrder order, OrderContext context) {
        String requester = order.getRequestedBy() == null ? "" : order.getRequestedBy().getNameForDisplay();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("uuid", order.getOrderUuid());
        payload.put("type", "testorder");
        payload.put("action", "NEW");
        payload.put("patient", context.patientUuid);
        payload.put("encounter", context.encounterUuid);
        payload.put("careSetting", careSettingUuid);
        payload.put("orderer", ordererProviderUuid);
        payload.put("concept", conceptFor(order.getStainName()));
        payload.put("urgency", "ROUTINE");
        payload.put("instructions", order.getStainName() + " (Requested via OpenELIS by " + requester + ", lab no. "
                + order.getSample().getAccessionNumber() + ")");
        return payload;
    }

    /**
     * The stain's own concept; a stain with none (such as one no longer on the
     * official list) is billed as the generic special stain.
     */
    private String conceptFor(String stainName) {
        Map<String, String> concepts = new LinkedHashMap<>();
        DEFAULT_STAIN_CONCEPTS.forEach((name, uuid) -> concepts.put(normalize(name), uuid));
        if (!GenericValidator.isBlankOrNull(stainConceptUuids)) {
            for (String entry : stainConceptUuids.split(";")) {
                String[] parts = entry.split("=", 2);
                if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                    concepts.put(normalize(parts[0]), parts[1].trim());
                }
            }
        }
        return concepts.getOrDefault(normalize(stainName), conceptUuid);
    }

    private static String normalize(String stainName) {
        return stainName == null ? "" : stainName.trim().toLowerCase(Locale.ROOT);
    }

    private OrderContext resolveContext(Sample sample) {
        if (!openMrsRestClient.isConfigured() || GenericValidator.isBlankOrNull(ordererProviderUuid)) {
            throw new SpecialStainOrderException(Code.NOT_CONFIGURED, "OpenMRS ordering is not configured");
        }
        JsonNode order = call(() -> openMrsRestClient
                .get("order/" + encode(sample.getReferringId()) + "?v=custom:(uuid,patient:(uuid),encounter:(uuid))"));
        String patientUuid = order == null ? null : order.path("patient").path("uuid").asText(null);
        String encounterUuid = order == null ? null : order.path("encounter").path("uuid").asText(null);
        if (patientUuid == null || encounterUuid == null) {
            throw new SpecialStainOrderException(Code.ORDER_NOT_FOUND,
                    "OpenMRS order not found: " + sample.getReferringId());
        }
        return new OrderContext(patientUuid, encounterUuid);
    }

    private void requireNeverPaid(ProgramStainOrder order) {
        // Read directly, not through the gate: money may be involved even when the
        // gate is switched off.
        OpenMrsPaymentStatus status = paymentVerificationService.verifyOrderPayment(order.getOrderUuid(), true)
                .getStatus();
        if (status == OpenMrsPaymentStatus.PENDING) {
            return;
        }
        if (status == null || status == OpenMrsPaymentStatus.UNKNOWN) {
            throw new SpecialStainOrderException(Code.PAYMENT_UNKNOWN, "Payment status is not known yet");
        }
        throw new SpecialStainOrderException(Code.ALREADY_PAID, "Special stain is already " + status);
    }

    private ProgramStainOrder find(Integer orderId, Sample sample) {
        return stainOrderService.getBySampleId(sample.getId()).stream().filter(o -> o.getId().equals(orderId))
                .findFirst()
                .orElseThrow(() -> new SpecialStainOrderException(Code.NOT_FOUND, "Special stain order not found"));
    }

    private static boolean isPaid(ProgramStainOrder order) {
        return order.getPaymentStatus() != null && order.getPaymentStatus().allowsSampleCollection();
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (OpenMrsRestException e) {
            throw new SpecialStainOrderException(Code.OPENMRS_UNAVAILABLE, e.getMessage());
        }
    }

    private static String orderPath(String orderUuid) {
        return "order/" + encode(orderUuid) + "?v=custom:(uuid,voided)";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static final class OrderContext {
        private final String patientUuid;
        private final String encounterUuid;

        private OrderContext(String patientUuid, String encounterUuid) {
            this.patientUuid = patientUuid;
            this.encounterUuid = encounterUuid;
        }
    }
}
