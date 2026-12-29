package org.openelisglobal.program.service.stain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.openmrs.OpenMrsPaymentStatus;
import org.openelisglobal.dataexchange.openmrs.PaymentVerificationResult;
import org.openelisglobal.dataexchange.openmrs.rest.OpenMrsRestClient;
import org.openelisglobal.dataexchange.openmrs.rest.OpenMrsRestException;
import org.openelisglobal.dataexchange.openmrs.service.OpenMrsPaymentVerificationService;
import org.openelisglobal.program.service.ProgramPaymentGateService;
import org.openelisglobal.program.service.stain.SpecialStainOrderException.Code;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder.Status;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.Silent.class)
public class SpecialStainOrderServiceTest {

    private static final String CASE_ORDER = "85e526e9-a806-4e0b-9190-657997eec2b7";
    private static final String STAIN_ORDER = "11111111-aaaa-4bbb-8ccc-222222222222";

    @Mock
    private OpenMrsRestClient client;
    @Mock
    private ProgramStainOrderService stainOrderService;
    @Mock
    private ProgramPaymentGateService gate;
    @Mock
    private OpenMrsPaymentVerificationService verification;
    @Mock
    private SystemUserService systemUserService;
    @Mock
    private ConfigurationProperties configurationProperties;
    @InjectMocks
    private SpecialStainOrderService service;

    private static final int CHECK_MINUTES = 5;
    /** The content's concept for PAS, so the bill line names the stain. */
    private static final String PAS_CONCEPT = "c6000011-6666-4a2b-8c3d-0e1f2a3b4c11";

    private final List<ProgramStainOrder> rows = new ArrayList<>();
    private final List<ProgramStainOrder> awaitingCheck = new ArrayList<>();
    private Sample sample;

    @Before
    public void setUp() throws Exception {
        ReflectionTestUtils.setField(service, "ordererProviderUuid", "provider");
        ReflectionTestUtils.setField(service, "careSettingUuid", "outpatient");
        ReflectionTestUtils.setField(service, "conceptUuid", "stain-concept");
        ReflectionTestUtils.setField(service, "cancelCheckMinutes", CHECK_MINUTES);
        when(stainOrderService.getCancelledAwaitingCheck()).thenReturn(awaitingCheck);
        enabled(true);
        when(client.isConfigured()).thenReturn(true);
        when(client.get(startsWith("order/" + CASE_ORDER))).thenReturn(json(
                "{\"uuid\":\"" + CASE_ORDER + "\",\"patient\":{\"uuid\":\"pat\"},\"encounter\":{\"uuid\":\"enc\"}}"));
        SystemUser user = new SystemUser();
        user.setFirstName("Abebe");
        user.setLastName("Kebede");
        when(systemUserService.get("1001")).thenReturn(user);
        when(stainOrderService.getBySampleId("2")).thenReturn(rows);
        when(stainOrderService.update(any())).thenAnswer(i -> i.getArgument(0));
        sample = new Sample();
        sample.setId("2");
        sample.setAccessionNumber("DEV01PATH26000000001");
        sample.setReferringId(CASE_ORDER);
    }

    @Test
    public void prepare_recordsOneOrderPerStain() {
        service.prepare(sample, List.of("PAS", "Giemsa"), "1001");

        ArgumentCaptor<ProgramStainOrder> saved = ArgumentCaptor.forClass(ProgramStainOrder.class);
        verify(stainOrderService, times(2)).save(saved.capture());
        assertEquals("PAS", saved.getAllValues().get(0).getStainName());
        assertEquals("Giemsa", saved.getAllValues().get(1).getStainName());
        assertEquals(Status.PENDING, saved.getAllValues().get(0).getStatus());
        assertFalse(saved.getAllValues().get(0).getOrderUuid().equals(saved.getAllValues().get(1).getOrderUuid()));
    }

    @Test
    public void nothingIsBilled_whenSwitchedOffOrCaseIsNotFromOpenMrs() {
        enabled(false);
        service.requireReady(sample);
        service.prepare(sample, List.of("PAS"), "1001");
        enabled(true);
        sample.setReferringId(null);
        service.requireReady(sample);
        service.prepare(sample, List.of("PAS"), "1001");

        verify(stainOrderService, never()).save(any());
        verify(client, never()).get(anyString());
    }

    @Test
    public void requireReady_failsWhenOpenMrsIsNotConfigured() {
        when(client.isConfigured()).thenReturn(false);
        assertCode(Code.NOT_CONFIGURED, () -> service.requireReady(sample));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void sendPending_ordersOnTheOriginalEncounter() {
        ProgramStainOrder order = row(Status.PENDING);

        service.sendPending(sample, "1001");

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(client).post(eq("order"), payload.capture());
        assertEquals(STAIN_ORDER, payload.getValue().get("uuid"));
        assertEquals("testorder", payload.getValue().get("type"));
        assertEquals("pat", payload.getValue().get("patient"));
        assertEquals("enc", payload.getValue().get("encounter"));
        assertEquals(PAS_CONCEPT, payload.getValue().get("concept"));
        assertTrue(((String) payload.getValue().get("instructions")).startsWith("PAS (Requested via OpenELIS by"));
        assertEquals(Status.SENT, order.getStatus());
    }

    @Test
    public void checkPayments_neverClearsAStainThatOpenMrsHasNotAccepted_evenWithTheGateOff() {
        ProgramStainOrder failed = row(Status.FAILED);
        when(gate.checkOrderPayment(anyString())).thenReturn(OpenMrsPaymentStatus.NOT_APPLICABLE);

        assertFalse(service.checkPayments(sample, "1001"));
        verify(gate, never()).checkOrderPayment(anyString());
        assertNull(failed.getPaymentStatus());
    }

    @Test
    public void checkPayments_withTheGateOff_clearsASentStain() {
        ProgramStainOrder sent = row(Status.SENT);
        when(gate.checkOrderPayment(STAIN_ORDER)).thenReturn(OpenMrsPaymentStatus.NOT_APPLICABLE);

        assertTrue(service.checkPayments(sample, "1001"));
        assertEquals(OpenMrsPaymentStatus.NOT_APPLICABLE, sent.getPaymentStatus());
    }

    @Test
    public void eachOfficialStainIsOrderedWithItsOwnConcept() {
        assertEquals(17, SpecialStainOrderService.DEFAULT_STAIN_CONCEPTS.size());
        assertEquals("c6000001-6666-4a2b-8c3d-0e1f2a3b4c01", sentConcept("Alcian Blue"));
        assertEquals("c6000006-6666-4a2b-8c3d-0e1f2a3b4c06", sentConcept("Grocott's Methenamine Silver"));
        assertEquals("c6000017-6666-4a2b-8c3d-0e1f2a3b4c17", sentConcept("Ziehl-Neelsen AFB"));
    }

    @Test
    public void stainNameIsMatchedIgnoringCaseAndSpaces() {
        assertEquals(PAS_CONCEPT, sentConcept("  pas "));
    }

    @Test
    public void aStainWithNoConceptOfItsOwnIsOrderedAsTheGenericSpecialStain() {
        assertEquals("stain-concept", sentConcept("Some Retired Stain"));
    }

    @Test
    public void theSettingOverridesOrAddsStainConcepts() {
        ReflectionTestUtils.setField(service, "stainConceptUuids",
                " PAS = site-pas ; New Stain=site-new;broken entry;Giemsa= ");

        assertEquals("site-pas", sentConcept("PAS"));
        assertEquals("site-new", sentConcept("new stain"));
        assertEquals("c6000005-6666-4a2b-8c3d-0e1f2a3b4c05", sentConcept("Giemsa"));
    }

    @SuppressWarnings("unchecked")
    private String sentConcept(String stainName) {
        rows.clear();
        ProgramStainOrder order = row(Status.PENDING);
        order.setStainName(stainName);
        clearInvocations(client);

        service.sendPending(sample, "1001");

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(client).post(eq("order"), payload.capture());
        return (String) payload.getValue().get("concept");
    }

    @Test
    public void sendPending_keepsRejectedOrderWithTheReason_andRetrySendsItAgain() {
        ProgramStainOrder order = row(Status.PENDING);
        when(client.post(eq("order"), any())).thenThrow(new OpenMrsRestException(400, "Payment method is not recorded"))
                .thenReturn(null);

        service.sendPending(sample, "1001");
        assertEquals(Status.FAILED, order.getStatus());
        assertEquals("Payment method is not recorded", order.getFailureReason());

        service.retry(7, sample, "1001");
        assertEquals(Status.SENT, order.getStatus());
        assertNull(order.getFailureReason());
    }

    @Test
    public void retry_doesNotBillTwice_whenOpenMrsAlreadyHasTheOrder() throws Exception {
        ProgramStainOrder order = row(Status.FAILED);
        existsInOpenMrs(false);

        service.retry(7, sample, "1001");

        verify(client, never()).post(anyString(), any());
        assertEquals(Status.SENT, order.getStatus());
    }

    @Test
    public void checkPayments_needsEveryStainPaid_andIgnoresCancelledOnes() {
        ProgramStainOrder order = row(Status.SENT);
        ProgramStainOrder cancelled = row(Status.CANCELLED);
        cancelled.setOrderUuid("cancelled");
        when(gate.checkOrderPayment(STAIN_ORDER)).thenReturn(OpenMrsPaymentStatus.PENDING);
        assertFalse(service.checkPayments(sample, "1001"));
        assertEquals(OpenMrsPaymentStatus.PENDING, order.getPaymentStatus());

        when(gate.checkOrderPayment(STAIN_ORDER)).thenReturn(OpenMrsPaymentStatus.PAID);
        assertTrue(service.checkPayments(sample, "1001"));
        assertTrue(service.checkPayments(sample, "1001"));
        verify(gate, times(2)).checkOrderPayment(STAIN_ORDER);
        verify(gate, never()).checkOrderPayment("cancelled");
    }

    @Test
    public void cancel_voidsAnUnpaidOrder() throws Exception {
        ProgramStainOrder order = row(Status.SENT);
        existsInOpenMrs(false);
        billing(OpenMrsPaymentStatus.PENDING);

        service.cancel(7, sample, "1001");

        verify(client).delete(startsWith("order/" + STAIN_ORDER + "?reason="));
        assertEquals(Status.CANCELLED, order.getStatus());
    }

    @Test
    public void cancel_refusesPaidOrUnknownPayment() throws Exception {
        ProgramStainOrder order = row(Status.SENT);
        existsInOpenMrs(false);
        billing(OpenMrsPaymentStatus.PAID);
        assertCode(Code.ALREADY_PAID, () -> service.cancel(7, sample, "1001"));
        billing(OpenMrsPaymentStatus.UNKNOWN);
        assertCode(Code.PAYMENT_UNKNOWN, () -> service.cancel(7, sample, "1001"));

        verify(client, never()).delete(anyString());
        assertEquals(Status.SENT, order.getStatus());
    }

    @Test
    public void cancel_needsNoVoid_whenOrderNeverReachedOpenMrsOrIsAlreadyVoided() throws Exception {
        ProgramStainOrder order = row(Status.FAILED);
        service.cancel(7, sample, "1001");
        assertEquals(Status.CANCELLED, order.getStatus());

        order.setStatus(Status.SENT);
        existsInOpenMrs(true);
        service.cancel(7, sample, "1001");
        assertEquals(Status.CANCELLED, order.getStatus());
        verify(client, never()).delete(anyString());
    }

    @Test
    public void cancel_schedulesALaterCheck_whenTheOrderIsInOpenMrs() throws Exception {
        ProgramStainOrder order = row(Status.SENT);
        existsInOpenMrs(false);
        billing(OpenMrsPaymentStatus.PENDING);
        long before = System.currentTimeMillis();

        service.cancel(7, sample, "1001");

        assertTrue(order.getCancelCheckUntil().getTime() >= before + CHECK_MINUTES * 60_000L);
    }

    @Test
    public void cancel_schedulesNoCheck_whenTheOrderNeverReachedOpenMrs() {
        ProgramStainOrder order = row(Status.FAILED);

        service.cancel(7, sample, "1001");

        assertNull(order.getCancelCheckUntil());
    }

    @Test
    public void recheckCancelled_voidsAgain_whenTheOrderCameBack() throws Exception {
        ProgramStainOrder order = awaitingCheck(-1);
        existsInOpenMrs(false);
        long before = System.currentTimeMillis();

        service.recheckCancelled();

        verify(client).delete(startsWith("order/" + STAIN_ORDER + "?reason="));
        assertEquals(Status.CANCELLED, order.getStatus());
        assertTrue(order.getCancelCheckUntil().getTime() >= before + CHECK_MINUTES * 60_000L);
    }

    @Test
    public void recheckCancelled_keepsWatching_whileTheWindowIsOpen() throws Exception {
        ProgramStainOrder order = awaitingCheck(2);
        Timestamp until = order.getCancelCheckUntil();
        existsInOpenMrs(true);

        service.recheckCancelled();

        verify(client, never()).delete(anyString());
        assertEquals(until, order.getCancelCheckUntil());
    }

    @Test
    public void recheckCancelled_stops_onceTheWindowHasPassedAndTheOrderIsStillVoided() throws Exception {
        ProgramStainOrder order = awaitingCheck(-1);
        existsInOpenMrs(true);

        service.recheckCancelled();

        verify(client, never()).delete(anyString());
        assertNull(order.getCancelCheckUntil());
    }

    @Test
    public void recheckCancelled_triesAgainLater_whenOpenMrsCannotBeReached() throws Exception {
        ProgramStainOrder unreachable = awaitingCheck(-1);
        Timestamp until = unreachable.getCancelCheckUntil();
        ProgramStainOrder other = awaitingCheck(-1);
        other.setOrderUuid("22222222-aaaa-4bbb-8ccc-333333333333");
        when(client.get(startsWith("order/" + STAIN_ORDER))).thenThrow(new OpenMrsRestException("down", null));
        when(client.get(startsWith("order/" + other.getOrderUuid()))).thenReturn(json("{\"voided\":true}"));

        service.recheckCancelled();

        assertEquals(until, unreachable.getCancelCheckUntil());
        assertNull(other.getCancelCheckUntil());
    }

    @Test
    public void anotherCasesOrderIsNotFound() {
        assertCode(Code.NOT_FOUND, () -> service.cancel(7, sample, "1001"));
    }

    private void enabled(boolean on) {
        when(configurationProperties.isPropertyValueEqual(Property.PATHOLOGY_SPECIAL_STAIN_BILLING_ENABLED, "true"))
                .thenReturn(on);
    }

    private void existsInOpenMrs(boolean voided) throws Exception {
        when(client.get(startsWith("order/" + STAIN_ORDER))).thenReturn(json("{\"voided\":" + voided + "}"));
    }

    private void billing(OpenMrsPaymentStatus status) {
        PaymentVerificationResult result = org.mockito.Mockito.mock(PaymentVerificationResult.class);
        when(result.getStatus()).thenReturn(status);
        when(verification.verifyOrderPayment(STAIN_ORDER, true)).thenReturn(result);
    }

    /** A cancelled order whose check window ends the given minutes from now. */
    private ProgramStainOrder awaitingCheck(int minutesFromNow) {
        ProgramStainOrder order = row(Status.CANCELLED);
        order.setCancelCheckUntil(new Timestamp(System.currentTimeMillis() + minutesFromNow * 60_000L));
        awaitingCheck.add(order);
        return order;
    }

    private ProgramStainOrder row(Status status) {
        ProgramStainOrder order = new ProgramStainOrder();
        order.setId(rows.isEmpty() ? 7 : 8);
        order.setSample(sample);
        order.setStainName("PAS");
        order.setOrderUuid(STAIN_ORDER);
        order.setStatus(status);
        rows.add(order);
        return order;
    }

    private static void assertCode(Code code, Runnable action) {
        try {
            action.run();
        } catch (SpecialStainOrderException e) {
            assertEquals(code, e.getCode());
            return;
        }
        fail("expected " + code);
    }

    private static JsonNode json(String text) throws Exception {
        return new ObjectMapper().readTree(text);
    }
}
