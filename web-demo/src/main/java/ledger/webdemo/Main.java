package ledger.webdemo;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import ledger.query.ingest.EventConsumer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Starts both services and exposes them to the page as one function, {@code ledgerJava(operation, argument)}. */
public final class Main {

    /** Marks an answer that is an error message; the page throws it. */
    private static final String FAILED = "FAILED ";

    private static Main instance;

    // Spring Boot's mapper, as query uses it: no settings of its own.
    static final JsonMapper JSON = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();

    private final Map<String, Service> services;
    private final EventConsumer consumer;

    private Main() {
        Service query = new Service(Query.class);
        services = Map.of("journal", new Service(Journal.class), "query", query);
        consumer = new EventConsumer(query.beans);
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
                case "http" -> instance.http(JSON.readTree(argument));
                case "consume" -> instance.consume(JSON.readTree(argument));
                case "sql" -> instance.sql(argument);
                default -> throw new IllegalArgumentException(operation);
            };
        } catch (Throwable e) {
            return FAILED + e;
        }
    }

    /** Routes as the gateway does: the service's prefix, then the path the service sees. */
    private String http(JsonNode request) {
        String uri = request.required("uri").asString();
        int end = uri.indexOf('/', 1);
        Service service = end < 0 ? null : services.get(uri.substring(1, end));
        if (service == null) {
            return "404 text/plain\n";
        }
        MockHttpServletResponse response = service.send(request.required("method").asString(), uri.substring(end),
                request.required("headers"), request.required("body").asString());
        return response.getStatus() + " " + Objects.requireNonNullElse(response.getContentType(), "text/plain") + "\n"
                + new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private String consume(JsonNode request) {
        return Boolean.toString(consumer.poll(request.required("topic").asString(), request.required("crash").asBoolean()));
    }

    /** For the page's own views and the demo's controls: the first column of the first row, or nothing. */
    private String sql(String sql) throws SQLException {
        try (Statement statement = Database.DATA_SOURCE.getConnection().createStatement()) {
            if (!statement.execute(sql)) {
                return "";
            }
            ResultSet rows = statement.getResultSet();
            return rows.next() ? rows.getString(1) : "";
        }
    }
}
