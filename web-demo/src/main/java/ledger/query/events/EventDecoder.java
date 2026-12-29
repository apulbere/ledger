package ledger.query.events;

import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for query's Avro decoder: the demo's events are JSON with the contract's field names. */
public final class EventDecoder {

    private final JsonMapper json;

    public EventDecoder(JsonMapper json) {
        this.json = json;
    }

    public <T> T decode(byte[] bytes, Function<JsonNode, T> schema) {
        return schema.apply(json.readTree(bytes));
    }
}
