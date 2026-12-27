package ledger.query.search;

import static ledger.query.Fixtures.credit;
import static ledger.query.Fixtures.customer;
import static ledger.query.Fixtures.debit;
import static ledger.query.Fixtures.held;
import static ledger.query.Fixtures.internal;
import static ledger.query.Fixtures.posting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import ledger.journal.events.TransactionPosted;
import ledger.query.Fixtures.Entry;
import ledger.query.TestcontainersConfiguration;
import ledger.query.ingest.PostingStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultHandler;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Scenarios of query/account-totals, with postings stored the way ingestion stores them. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TotalsWebTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    // Totals by account type see every test's postings, so each test has a day of its own, away from other classes.
    private static final AtomicInteger DAYS = new AtomicInteger();

    @Autowired
    WebApplicationContext context;

    @Autowired
    PostingStore store;

    MockMvc mvc;
    Instant day;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        day = Instant.parse("2031-01-01T00:00:00Z").plus(Duration.ofDays(DAYS.getAndIncrement()));
    }

    private TransactionPosted stored(String type, Entry... entries) {
        return storedAt(day.plusSeconds(3600), type, entries);
    }

    private TransactionPosted storedAt(Instant occurredAt, String type, Entry... entries) {
        TransactionPosted posting = posting(type, occurredAt, List.of(entries));
        store.store(posting);
        return posting;
    }

    private static MockHttpServletRequestBuilder ofAccount(String accountId) {
        return get("/totals").param("accountId", accountId);
    }

    private MockHttpServletRequestBuilder ofType(String accountType) {
        return get("/totals").param("accountType", accountType)
                .param("occurredFrom", day.toString()).param("occurredTo", day.plus(Duration.ofDays(1)).toString());
    }

    /** Items as "currency type postingCount debits/credits", in response order. */
    private List<String> totals(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mvc.perform(request).andDo(OpenApiContract.conforms()).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(body).isEqualTo(200);
        List<String> items = new ArrayList<>();
        JSON.readTree(body).get("items").forEach(i -> items.add(i.get("currency").asString() + " "
                + i.get("type").asString() + " " + i.get("postingCount").asLong() + " "
                + i.get("debits").asLong() + "/" + i.get("credits").asLong()));
        return items;
    }

    @Test
    void interchangeByType() throws Exception {
        String a = customer(), visa = internal(), interchange = internal();
        stored("CARD_CLEARING", held(debit(a, 5730, "EUR")), credit(visa, 5719, "EUR"), credit(interchange, 11, "EUR"));
        stored("CARD_CLEARING", held(debit(a, 5000, "EUR")), credit(visa, 4990, "EUR"), credit(interchange, 10, "EUR"));
        stored("CARD_REFUND", credit(a, 5000, "EUR"), debit(visa, 4990, "EUR"), debit(interchange, 10, "EUR"));

        // Only the account's own entries: neither the customer's nor settlement's amounts appear.
        assertThat(totals(ofAccount(interchange))).containsExactly("EUR CARD_CLEARING 2 0/21", "EUR CARD_REFUND 1 10/0");
    }

    @Test
    void orderedByCurrencyThenTypeAndNeverAddedAcrossCurrencies() throws Exception {
        String visa = internal();
        stored("CARD_CLEARING", debit(customer(), 20, "USD"), credit(visa, 20, "USD"));
        stored("CARD_REFUND", credit(customer(), 5, "EUR"), debit(visa, 5, "EUR"));
        stored("CARD_CLEARING", debit(customer(), 11, "EUR"), credit(visa, 11, "EUR"));
        // Code point order: a language-aware collation would ignore the underscore and put this first.
        stored("CARDS_OTHER", debit(customer(), 1, "EUR"), credit(visa, 1, "EUR"));

        assertThat(totals(ofAccount(visa))).containsExactly(
                "EUR CARDS_OTHER 1 0/1", "EUR CARD_CLEARING 1 0/11", "EUR CARD_REFUND 1 5/0", "USD CARD_CLEARING 1 0/20");
    }

    @Test
    void severalEntriesOfOnePostingCountOnce() throws Exception {
        String fees = internal();
        stored("TEST_POSTING", credit(fees, 100, "EUR"), debit(fees, 30, "EUR"), debit(internal(), 70, "EUR"));

        assertThat(totals(ofAccount(fees))).containsExactly("EUR TEST_POSTING 1 30/100");
    }

    @Test
    void nothingSelectedGivesNoItems() throws Exception {
        assertThat(totals(ofAccount(internal()))).isEmpty();
        assertThat(totals(ofType("INTERNAL"))).isEmpty();
    }

    @Test
    void allAccountsOfAType() throws Exception {
        String a = customer(), b = customer(), visa = internal(), nostro = internal();
        stored("CARD_CLEARING", held(debit(a, 5730, "EUR")), credit(visa, 5730, "EUR"));
        stored("CARD_CLEARING", held(debit(b, 5000, "EUR")), credit(visa, 5000, "EUR"));
        stored("TOP_UP", credit(a, 10000, "EUR"), debit(nostro, 10000, "EUR"));

        assertThat(totals(ofType("CUSTOMER"))).containsExactly("EUR CARD_CLEARING 2 10730/0", "EUR TOP_UP 1 0/10000");
        assertThat(totals(ofType("INTERNAL"))).containsExactly("EUR CARD_CLEARING 2 0/10730", "EUR TOP_UP 1 10000/0");
    }

    @Test
    void oneCustomerAccountInBothBuckets() throws Exception {
        String a = customer();
        stored("CARD_AUTHORIZATION", debit(a, 5730, "EUR"), held(credit(a, 5730, "EUR")));
        stored("CARD_CLEARING", held(debit(a, 5730, "EUR")), credit(a, 730, "EUR"), credit(internal(), 5000, "EUR"));

        assertThat(totals(ofAccount(a))).containsExactly(
                "EUR CARD_AUTHORIZATION 1 5730/5730", "EUR CARD_CLEARING 1 5730/730");
    }

    @Test
    void postingBetweenTwoAccountsOfTheTypeCountsOnce() throws Exception {
        stored("TEST_TRANSFER", debit(customer(), 1000, "EUR"), credit(customer(), 1000, "EUR"));

        assertThat(totals(ofType("CUSTOMER"))).containsExactly("EUR TEST_TRANSFER 1 1000/1000");
    }

    @Test
    void periodIsInclusiveExclusiveAndLatePostingsJoinIt() throws Exception {
        String visa = internal();
        int amount = 1;
        for (String at : List.of("2026-10-31T23:59:59Z", "2026-11-01T00:00:00Z", "2026-11-30T23:59:59Z",
                "2026-12-01T00:00:00Z")) {
            storedAt(Instant.parse(at), "TEST_POSTING", debit(internal(), amount, "EUR"), credit(visa, amount, "EUR"));
            amount *= 10;
        }

        assertThat(november(visa)).containsExactly("EUR TEST_POSTING 2 0/110");
        assertThat(totals(ofAccount(visa).param("occurredFrom", "2026-11-01T00:00:00Z")))
                .containsExactly("EUR TEST_POSTING 3 0/1110");
        assertThat(totals(ofAccount(visa).param("occurredTo", "2026-11-01T01:00:00+01:00")))
                .containsExactly("EUR TEST_POSTING 1 0/1");
        assertThat(totals(ofAccount(visa))).containsExactly("EUR TEST_POSTING 4 0/1111");

        storedAt(Instant.parse("2026-11-15T12:00:00Z"), "TEST_POSTING", debit(internal(), 7, "EUR"), credit(visa, 7, "EUR"));

        assertThat(november(visa)).containsExactly("EUR TEST_POSTING 3 0/117");
    }

    private List<String> november(String accountId) throws Exception {
        return totals(ofAccount(accountId)
                .param("occurredFrom", "2026-11-01T00:00:00Z").param("occurredTo", "2026-12-01T00:00:00Z"));
    }

    @Test
    void redeliveredPostingCountsOnce() throws Exception {
        String interchange = internal();
        TransactionPosted t1 = stored("CARD_CLEARING", debit(customer(), 11, "EUR"), credit(interchange, 11, "EUR"));
        store.store(t1);

        assertThat(totals(ofAccount(interchange))).containsExactly("EUR CARD_CLEARING 1 0/11");
    }

    @Test
    void invalidParametersAreRejected() throws Exception {
        ResultHandler schema = OpenApiContract.rejectedBySchema();
        rejected(ofAccount("int_settlement"), "accountId", schema);
        rejected(ofAccount("cus_42"), "accountId", schema);
        rejected(get("/totals").param("accountType", "customer"), "accountType", schema);
        rejected(ofAccount(internal()).param("occurredFrom", "2026-11"), "occurredFrom", schema);
        rejected(ofAccount(internal()).param("occurredTo", "yesterday"), "occurredTo", schema);
        // Valid per the schema, which cannot express these rules.
        rejected(get("/totals"), "accountId", OpenApiContract.conforms());
        rejected(ofAccount("int_INTERCHANGE_INCOME").param("accountType", "INTERNAL"), "accountType",
                OpenApiContract.conforms());
        rejected(ofAccount(internal()).param("occurredFrom", "2026-11-01T00:00:00Z")
                .param("occurredTo", "2026-11-01T00:00:00Z"), "occurredTo", OpenApiContract.conforms());
    }

    private void rejected(MockHttpServletRequestBuilder request, String parameter, ResultHandler contract)
            throws Exception {
        MvcResult result = mvc.perform(request).andDo(contract).andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(body).isEqualTo(400);
        assertThat(result.getResponse().getContentType()).isEqualTo("application/problem+json");
        JsonNode problem = JSON.readTree(body);
        assertThat(problem.get("code").asString()).isEqualTo("INVALID_PARAMETER");
        assertThat(problem.get("parameter").asString()).isEqualTo(parameter);
    }
}
