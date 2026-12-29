package ledger.webdemo;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import ledger.journal.Journal;
import ledger.query.ingest.EventConsumer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class Main {

    private static final String FAILED = "FAILED ";

    private static Main instance;

    private final Map<String, InBrowserService> services;
    private final EventConsumer consumer;
    private final JsonMapper json;
    private final JdbcTemplate jdbc;

    private Main() {
        InBrowserService query = new InBrowserService(Query.class);
        services = Map.of("journal", new InBrowserService(Journal.class), "query", query);
        consumer = new EventConsumer(query.beans);
        json = query.beans.getBean(JsonMapper.class);
        jdbc = query.beans.getBean(JdbcTemplate.class);
    }

    @JS.Coerce
    @JS("globalThis.ledgerJava = handler;")
    private static native void export(BiFunction<JSString, JSString, JSString> handler);

    public static void main(String[] args) {
        export((operation, argument) -> JSString.of(answer(operation.asString(), argument.asString())));
    }

    private static String answer(String operation, String argument) {
        try {
            if (instance == null) {
                instance = new Main();
            }
            return switch (operation) {
                case "http" -> instance.http(instance.json.readTree(argument));
                case "consume" -> Boolean.toString(instance.consumer.poll(argument));
                case "sql" -> instance.jdbc.queryForObject(argument, String.class);
                default -> throw new IllegalArgumentException(operation);
            };
        } catch (Throwable e) {
            return FAILED + e;
        }
    }

    private String http(JsonNode request) {
        String uri = request.required("uri").asString();
        int end = uri.indexOf('/', 1);
        InBrowserService service = end < 0 ? null : services.get(uri.substring(1, end));
        if (service == null) {
            return "404 text/plain\n";
        }
        MockHttpServletResponse response = service.send(request.required("method").asString(), uri.substring(end),
                request.required("headers"), request.required("body").asString());
        return response.getStatus() + " " + Objects.requireNonNullElse(response.getContentType(), "text/plain") + "\n"
                + new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    }
}
