package org.openelisglobal.dataexchange.openmrs.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class OpenMrsRestClientTest {

    private HttpServer openMrs;
    private CloseableHttpClient httpClient;
    private final List<String> cookiesReceived = new ArrayList<>();
    private final List<String> authorizationsReceived = new ArrayList<>();
    private OpenMrsRestClient client;

    @Before
    public void setUp() throws Exception {
        // Stands in for OpenMRS: every answer opens a session and sets its cookie,
        // as OpenMRS does for a basic-auth request.
        openMrs = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        openMrs.createContext("/openmrs/ws/rest/v1/", exchange -> {
            cookiesReceived.add(exchange.getRequestHeaders().getFirst("Cookie"));
            authorizationsReceived.add(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"uuid\":\"order-1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Set-Cookie",
                    "JSESSIONID=session-" + cookiesReceived.size() + "; Path=/openmrs");
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        openMrs.start();

        // The application's shared client keeps cookies between calls by default.
        httpClient = HttpClients.createDefault();
        client = new OpenMrsRestClient();
        ReflectionTestUtils.setField(client, "httpClient", httpClient);
        ReflectionTestUtils.setField(client, "baseUri",
                "http://127.0.0.1:" + openMrs.getAddress().getPort() + "/openmrs/ws/rest/v1/");
        ReflectionTestUtils.setField(client, "username", "user");
        ReflectionTestUtils.setField(client, "password", "pass");
    }

    @After
    public void tearDown() throws Exception {
        openMrs.stop(0);
        httpClient.close();
    }

    @Test
    public void neverSendsBackASessionCookie_soAnExpiredOpenMrsSessionCannotRefuseTheCall() {
        // OpenMRS ends a session after 30 idle minutes and then answers 401 to a call
        // that still carries its cookie, even with a correct basic-auth login.
        assertNotNull(client.get("order/order-1"));
        assertNotNull(client.get("order/order-1"));

        assertEquals(2, cookiesReceived.size());
        assertNull("first call", cookiesReceived.get(0));
        assertNull("second call sent the earlier session cookie", cookiesReceived.get(1));
    }

    @Test
    public void logsInOnEveryCall() {
        client.get("order/order-1");
        client.get("order/order-1");

        assertEquals(2, authorizationsReceived.size());
        for (String authorization : authorizationsReceived) {
            assertTrue(authorization, authorization != null && authorization.startsWith("Basic "));
        }
    }
}
