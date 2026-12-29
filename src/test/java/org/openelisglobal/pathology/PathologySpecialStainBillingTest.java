package org.openelisglobal.pathology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import javax.xml.parsers.DocumentBuilderFactory;
import org.hl7.fhir.r4.model.Task;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl.FhirOperations;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.dataexchange.openmrs.OpenMrsPaymentStatus;
import org.openelisglobal.dataexchange.openmrs.PaymentVerificationResult;
import org.openelisglobal.dataexchange.openmrs.rest.OpenMrsRestClient;
import org.openelisglobal.dataexchange.openmrs.service.OpenMrsPaymentVerificationService;
import org.openelisglobal.program.service.PathologySampleService;
import org.openelisglobal.program.service.ProgramPaymentGateService;
import org.openelisglobal.program.service.stain.ProgramStainOrderService;
import org.openelisglobal.program.service.stain.SpecialStainOrderException;
import org.openelisglobal.program.service.stain.SpecialStainOrderException.Code;
import org.openelisglobal.program.service.stain.SpecialStainOrderService;
import org.openelisglobal.program.valueholder.pathology.PathologySample.PathologyStatus;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Special stains requested on an OpenMRS case are billed one by one, and only
 * the stain waits for payment.
 */
public class PathologySpecialStainBillingTest extends BaseWebContextSensitiveTest {

    private static final int CASE_ID = 3;
    private static final String USER_ID = "1001";

    @Autowired
    private PathologySampleService pathologySampleService;
    @Autowired
    private SpecialStainOrderService specialStainOrderService;
    @Autowired
    private ProgramStainOrderService stainOrderService;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private SampleService sampleService;
    @Autowired
    private IStatusService statusService;
    @Autowired
    private FhirTransformService fhirTransformService;

    private JdbcTemplate jdbcTemplate;
    private Object target;
    private Object originalGate;
    private Object originalClient;
    private Object originalConfiguration;
    private Object originalVerification;
    private OpenMrsRestClient client;
    private ProgramPaymentGateService gate;
    private String sampleId;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/pathology-sample.xml");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("DELETE FROM program_stain_order");
        sampleId = pathologySampleService.get(CASE_ID).getSample().getId();
        jdbcTemplate.update("UPDATE sample SET referring_id = ? WHERE id = ?", "85e526e9-a806-4e0b-9190-657997eec2b7",
                Integer.valueOf(sampleId));

        target = AopTestUtils.getUltimateTargetObject(specialStainOrderService);
        originalGate = ReflectionTestUtils.getField(target, "paymentGateService");
        originalClient = ReflectionTestUtils.getField(target, "openMrsRestClient");
        originalConfiguration = ReflectionTestUtils.getField(target, "configurationProperties");
        originalVerification = ReflectionTestUtils.getField(target, "paymentVerificationService");
        gate = mock(ProgramPaymentGateService.class);
        client = mock(OpenMrsRestClient.class);
        ConfigurationProperties configuration = mock(ConfigurationProperties.class);
        when(configuration.isPropertyValueEqual(Property.PATHOLOGY_SPECIAL_STAIN_BILLING_ENABLED, "true"))
                .thenReturn(true);
        ReflectionTestUtils.setField(target, "paymentGateService", gate);
        ReflectionTestUtils.setField(target, "openMrsRestClient", client);
        ReflectionTestUtils.setField(target, "configurationProperties", configuration);
        when(gate.checkOrderPayment(anyString())).thenReturn(OpenMrsPaymentStatus.PENDING);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(target, "paymentGateService", originalGate);
        ReflectionTestUtils.setField(target, "openMrsRestClient", originalClient);
        ReflectionTestUtils.setField(target, "configurationProperties", originalConfiguration);
        ReflectionTestUtils.setField(target, "paymentVerificationService", originalVerification);
        jdbcTemplate.update("DELETE FROM program_stain_order");
    }

    @Test
    public void request_recordsOneBilledOrderPerStain() {
        request("PAS", "Giemsa", "PAS");

        assertEquals(List.of("PAS", "Giemsa"),
                orders().stream().map(ProgramStainOrder::getStainName).collect(Collectors.toList()));
        assertEquals(2, openRequests());
        assertTrue(specialStainOrderService.isStainOrder(orders().get(0).getOrderUuid()));
        assertFalse(specialStainOrderService.isStainOrder("85e526e9-a806-4e0b-9190-657997eec2b7"));
    }

    @Test
    public void start_waitsForPayment() {
        request("PAS");
        assertCode(Code.NOT_PAID, () -> pathologySampleService.startSpecialStain(CASE_ID, USER_ID));
        assertEquals(PathologyStatus.ADDITIONAL_REQUEST, status());

        when(gate.checkOrderPayment(anyString())).thenReturn(OpenMrsPaymentStatus.PAID);
        pathologySampleService.startSpecialStain(CASE_ID, USER_ID);
        assertEquals(PathologyStatus.SLICING, status());
    }

    @Test
    public void signOut_isRefusedWhileAnUnpaidStainIsOpen() {
        request("PAS");
        assertCode(Code.UNPAID_STAIN_OPEN, () -> pathologySampleService.signOut(CASE_ID, "m", "c", List.of(), USER_ID));
        assertEquals(PathologyStatus.ADDITIONAL_REQUEST, status());
    }

    @Test
    public void cancel_returnsTheCaseToThePathologistOnceNoStainIsLeft() {
        request("PAS", "Giemsa");

        pathologySampleService.cancelSpecialStain(CASE_ID, orders().get(0).getId(), USER_ID);
        assertEquals(PathologyStatus.ADDITIONAL_REQUEST, status());
        assertEquals(1, openRequests());

        pathologySampleService.cancelSpecialStain(CASE_ID, orders().get(1).getId(), USER_ID);
        assertEquals(PathologyStatus.READY_PATHOLOGIST, status());
        assertEquals(0, openRequests());
    }

    @Test
    public void cancelledOrderIsVoidedAgain_whenOpenMrsBringsItBack_untilTheCheckWindowEnds() throws Exception {
        ProgramStainOrder order = new ProgramStainOrder();
        order.setSample(pathologySampleService.get(CASE_ID).getSample());
        order.setStainName("PAS");
        order.setOrderUuid("33333333-aaaa-4bbb-8ccc-444444444444");
        order.setStatus(ProgramStainOrder.Status.SENT);
        order.setSysUserId(USER_ID);
        Integer id = stainOrderService.insert(order);
        when(client.isConfigured()).thenReturn(true);
        orderInOpenMrs(order, false);
        notPaid(order);

        specialStainOrderService.cancel(id, order.getSample(), USER_ID);
        assertNotNull(cancelCheckUntil(id));
        assertEquals(1, stainOrderService.getCancelledAwaitingCheck().size());

        // The OpenMRS lab sync saved the order it read before the void.
        specialStainOrderService.recheckCancelled();
        verify(client, times(2)).delete(startsWith("order/" + order.getOrderUuid() + "?reason="));
        assertNotNull(cancelCheckUntil(id));

        orderInOpenMrs(order, true);
        jdbcTemplate.update("UPDATE program_stain_order SET cancel_check_until = ? WHERE id = ?",
                new Timestamp(System.currentTimeMillis() - 1000), id);
        specialStainOrderService.recheckCancelled();
        assertNull(cancelCheckUntil(id));
        assertTrue(stainOrderService.getCancelledAwaitingCheck().isEmpty());
        verify(client, times(2)).delete(anyString());
    }

    @Test
    public void cancelFromTheCaseView_schedulesTheLaterCheck() throws Exception {
        request("PAS");
        ProgramStainOrder order = orders().get(0);
        when(client.isConfigured()).thenReturn(true);
        orderInOpenMrs(order, false);
        notPaid(order);

        pathologySampleService.cancelSpecialStain(CASE_ID, order.getId(), USER_ID);

        verify(client).delete(startsWith("order/" + order.getOrderUuid() + "?reason="));
        assertNotNull(cancelCheckUntil(order.getId()));
    }

    @Test
    public void signOutPush_completesTheStainOrdersSentToOpenMrs() throws Exception {
        ProgramStainOrder order = new ProgramStainOrder();
        order.setSample(pathologySampleService.get(CASE_ID).getSample());
        order.setStainName("Giemsa");
        order.setOrderUuid("44444444-aaaa-4bbb-8ccc-555555555555");
        order.setStatus(ProgramStainOrder.Status.SENT);
        order.setPaymentStatus(OpenMrsPaymentStatus.PAID);
        order.setSysUserId(USER_ID);
        stainOrderService.insert(order);
        // The result push needs the case's patient.
        jdbcTemplate.update("INSERT INTO person (id, last_name, first_name, lastupdated)"
                + " VALUES (9301, 'Stain', 'Test', now()) ON CONFLICT (id) DO NOTHING");
        jdbcTemplate.update("INSERT INTO patient (id, person_id, lastupdated)"
                + " VALUES (9301, 9301, now()) ON CONFLICT (id) DO NOTHING");
        jdbcTemplate.update("DELETE FROM sample_human WHERE samp_id = ?", Integer.valueOf(sampleId));
        jdbcTemplate.update(
                "INSERT INTO sample_human (id, samp_id, patient_id, lastupdated)" + " VALUES (9301, ?, 9301, now())",
                Integer.valueOf(sampleId));

        Object transform = AopTestUtils.getUltimateTargetObject(fhirTransformService);
        Object originalPersistance = ReflectionTestUtils.getField(transform, "fhirPersistanceService");
        FhirPersistanceService persistance = mock(FhirPersistanceService.class);
        Task stainTask = new Task();
        stainTask.setId("stain-task");
        stainTask.setStatus(Task.TaskStatus.ACCEPTED);
        when(persistance.getTaskBasedOnServiceRequest(anyString())).thenReturn(Optional.empty());
        when(persistance.getTaskBasedOnServiceRequest(order.getOrderUuid())).thenReturn(Optional.of(stainTask));
        when(persistance.getServiceRequestByReferingId(anyString())).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(transform, "fhirPersistanceService", persistance);
        try {
            // Other test classes load fixtures that replace status_of_sample, so make sure
            // the "Testing finished" order status exists and the status cache sees it.
            jdbcTemplate.update("INSERT INTO status_of_sample (id, description, code, status_type, lastupdated, name,"
                    + " display_key, is_active) SELECT (SELECT COALESCE(MAX(id), 0) + 1 FROM status_of_sample),"
                    + " 'All tests have been run on this order', 1, 'ORDER', now(), 'Testing finished',"
                    + " 'status.sample.finished', 'Y' WHERE NOT EXISTS (SELECT 1 FROM status_of_sample"
                    + " WHERE name = 'Testing finished' AND status_type = 'ORDER')");
            statusService.refreshCache();
            // What sign-out pushes after its commit: the case, now finished.
            jdbcTemplate.update("UPDATE sample SET status_id = ? WHERE id = ?",
                    Integer.valueOf(statusService.getStatusID(OrderStatus.Finished)), Integer.valueOf(sampleId));
            Sample finished = sampleService.get(sampleId);
            fhirTransformService.transformPersistResultValidationFhirObjects(new ArrayList<>(), new ArrayList<>(),
                    new ArrayList<>(), new ArrayList<>(), new ArrayList<>(List.of(finished)), new ArrayList<>(), "m",
                    "c", List.of(), "g");

            ArgumentCaptor<FhirOperations> pushed = ArgumentCaptor.forClass(FhirOperations.class);
            verify(persistance, timeout(10000)).createUpdateFhirResourcesInFhirStore(pushed.capture());
            Map<?, ?> updates = (Map<?, ?>) ReflectionTestUtils.getField(pushed.getValue(), "updateResources");
            assertTrue("pushed: " + updates.keySet(), updates.containsKey("Task/stain-task"));
            assertEquals(Task.TaskStatus.COMPLETED, stainTask.getStatus());
        } finally {
            ReflectionTestUtils.setField(transform, "fhirPersistanceService", originalPersistance);
            jdbcTemplate.update("DELETE FROM sample_human WHERE id = 9301");
        }
    }

    @Test
    public void officialStainListIsActive_andRoutineHAndEIsNot() throws Exception {
        // Other tests' datasets empty the dictionary tables, so start from a known
        // state here.
        Integer category = pathologistRequestsCategory();
        jdbcTemplate.update("INSERT INTO dictionary (id, is_active, lastupdated, dict_entry, dictionary_category_id)"
                + " SELECT nextval('dictionary_seq'), 'Y', now(), 'Stain Haematoxylin and Eosin', ?"
                + " WHERE NOT EXISTS (SELECT 1 FROM dictionary WHERE dictionary_category_id = ?"
                + " AND dict_entry = 'Stain Haematoxylin and Eosin')", category, category);
        jdbcTemplate.update("UPDATE dictionary SET is_active = 'Y' WHERE dictionary_category_id = ?"
                + " AND dict_entry = 'Stain Haematoxylin and Eosin'", category);

        jdbcTemplate.execute(changeSetSql("046-official-special-stain-list"));

        List<String> active = jdbcTemplate.queryForList(
                "SELECT dict_entry FROM dictionary"
                        + " WHERE dictionary_category_id = ? AND is_active = 'Y' ORDER BY sort_order",
                String.class, category);
        assertEquals(17, active.size());
        assertEquals("Alcian Blue", active.get(0));
        assertEquals("Ziehl-Neelsen AFB", active.get(16));
        assertEquals(List.of("N"),
                jdbcTemplate.queryForList(
                        "SELECT is_active FROM dictionary"
                                + " WHERE dictionary_category_id = ? AND dict_entry = 'Stain Haematoxylin and Eosin'",
                        String.class, category));
    }

    private Integer pathologistRequestsCategory() {
        List<Integer> ids = jdbcTemplate
                .queryForList("SELECT id FROM dictionary_category WHERE name = 'pathologist_requests'", Integer.class);
        if (!ids.isEmpty()) {
            return ids.get(0);
        }
        return jdbcTemplate.queryForObject("INSERT INTO dictionary_category (id, description, local_abbrev, name,"
                + " lastupdated) VALUES (nextval('dictionary_category_seq'), 'Pathology - Pathologist Requests',"
                + " 'PathReq', 'pathologist_requests', now()) RETURNING id", Integer.class);
    }

    /**
     * The SQL of one changeset in the special stain changelog, so the test runs the
     * real migration.
     */
    private String changeSetSql(String changeSetId) throws Exception {
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("liquibase/3.4.x.x/046-special-stain-billing.xml")) {
            NodeList changeSets = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in)
                    .getElementsByTagName("changeSet");
            for (int i = 0; i < changeSets.getLength(); i++) {
                Element changeSet = (Element) changeSets.item(i);
                if (changeSetId.equals(changeSet.getAttribute("id"))) {
                    return changeSet.getElementsByTagName("sql").item(0).getTextContent();
                }
            }
        }
        throw new IllegalStateException("changeset not found: " + changeSetId);
    }

    /** Requests the stains and, like the real request, has OpenMRS accept them. */
    private void request(String... stains) {
        pathologySampleService.requestSpecialStains(CASE_ID, "m", "c", List.of(), List.of(stains), USER_ID);
        for (ProgramStainOrder order : orders()) {
            if (order.getStatus() == ProgramStainOrder.Status.PENDING) {
                order.setStatus(ProgramStainOrder.Status.SENT);
                stainOrderService.update(order);
            }
        }
    }

    private List<ProgramStainOrder> orders() {
        return stainOrderService.getBySampleId(sampleId);
    }

    private void orderInOpenMrs(ProgramStainOrder order, boolean voided) throws Exception {
        when(client.get(startsWith("order/" + order.getOrderUuid())))
                .thenReturn(new ObjectMapper().readTree("{\"voided\":" + voided + "}"));
    }

    private void notPaid(ProgramStainOrder order) {
        OpenMrsPaymentVerificationService verification = mock(OpenMrsPaymentVerificationService.class);
        PaymentVerificationResult result = mock(PaymentVerificationResult.class);
        when(result.getStatus()).thenReturn(OpenMrsPaymentStatus.PENDING);
        when(verification.verifyOrderPayment(eq(order.getOrderUuid()), eq(true))).thenReturn(result);
        ReflectionTestUtils.setField(target, "paymentVerificationService", verification);
    }

    private Timestamp cancelCheckUntil(Integer id) {
        return jdbcTemplate.queryForObject("SELECT cancel_check_until FROM program_stain_order WHERE id = ?",
                Timestamp.class, id);
    }

    private PathologyStatus status() {
        return pathologySampleService.get(CASE_ID).getStatus();
    }

    private int openRequests() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pathology_request WHERE pathology_sample_id = ? AND status = 'OPENED'",
                Integer.class, CASE_ID);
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
}
