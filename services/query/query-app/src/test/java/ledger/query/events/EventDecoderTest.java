package ledger.query.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import ledger.journal.events.BalanceChanged;
import ledger.journal.events.BalanceKey;
import ledger.journal.events.TransactionPosted;
import ledger.query.Fixtures;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.junit.jupiter.api.Test;

class EventDecoderTest {

    /** The posting contract before {@code type} was added, still the writer schema of older events. */
    private static final Schema UNTYPED_POSTING = without("type", TransactionPosted.getClassSchema());

    private static final Map<Integer, Schema> REGISTRY = Map.of(
            1, BalanceKey.getClassSchema(),
            2, BalanceChanged.getClassSchema(),
            3, UNTYPED_POSTING);

    private final EventDecoder decoder = new EventDecoder(id -> {
        Schema schema = REGISTRY.get(id);
        if (schema == null) {
            throw new EventDecodingException("Schema " + id + " not available");
        }
        return schema;
    });

    private static BalanceChanged balance() {
        return BalanceChanged.newBuilder()
                .setAccountId("cus_A").setCurrency("EUR").setVersion(3)
                .setLastTransactionId("019ab7c4-5e2f-7a31-9c0d-4b8e2f6a1d37")
                .setAvailableDebit(200).setAvailableCredit(1000).setHeldDebit(0).setHeldCredit(50)
                .build();
    }

    @Test
    void decodesValidRecord() {
        BalanceChanged decoded = decoder.decode(WireFormat.encode(2, balance()), BalanceChanged.getClassSchema());

        assertThat(decoded).isEqualTo(balance());
        assertThat(decoded.getAccountId()).isInstanceOf(String.class);
    }

    @Test
    void postingWrittenBeforeTypeExistedHasNullType() {
        TransactionPosted posting = Fixtures.posting(Instant.parse("2026-11-21T10:00:00Z"),
                Fixtures.debit("int_BANK_NOSTRO_EUR", 1, "EUR"), Fixtures.credit("int_SETTLEMENT_VISA", 1, "EUR"));
        GenericRecord untyped = new GenericData.Record(UNTYPED_POSTING);
        UNTYPED_POSTING.getFields().forEach(f -> untyped.put(f.name(), posting.get(f.name())));

        TransactionPosted decoded = decoder.decode(WireFormat.encode(3, untyped), TransactionPosted.getClassSchema());

        assertThat(decoded).isEqualTo(TransactionPosted.newBuilder(posting).setType(null).build());
    }

    private static Schema without(String field, Schema schema) {
        return Schema.createRecord(schema.getName(), schema.getDoc(), schema.getNamespace(), false,
                schema.getFields().stream()
                        .filter(f -> !f.name().equals(field))
                        .map(f -> new Schema.Field(f, f.schema()))
                        .collect(Collectors.toList()));
    }

    @Test
    void rejectsWrongMagicByte() {
        byte[] bytes = WireFormat.encode(2, balance());
        bytes[0] = 1;

        assertThatThrownBy(() -> decoder.decode(bytes, BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class)
                .hasMessageContaining("magic byte 1");
    }

    @Test
    void rejectsUnknownSchemaId() {
        assertThatThrownBy(() -> decoder.decode(WireFormat.encode(99, balance()), BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class)
                .hasMessageContaining("99");
    }

    @Test
    void rejectsTruncatedBody() {
        byte[] bytes = WireFormat.encode(2, balance());

        assertThatThrownBy(() -> decoder.decode(Arrays.copyOf(bytes, bytes.length - 3), BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class);
    }

    @Test
    void rejectsMissingHeader() {
        assertThatThrownBy(() -> decoder.decode(new byte[] {0, 0}, BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class);
        assertThatThrownBy(() -> decoder.decode(null, BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class);
    }

    @Test
    void rejectsTrailingBytes() {
        byte[] bytes = WireFormat.encode(2, balance());
        byte[] longer = Arrays.copyOf(bytes, bytes.length + 2);

        assertThatThrownBy(() -> decoder.decode(longer, BalanceChanged.getClassSchema()))
                .isInstanceOf(EventDecodingException.class);
    }
}
