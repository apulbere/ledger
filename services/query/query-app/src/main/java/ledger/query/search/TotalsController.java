package ledger.query.search;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class TotalsController {

    private final AccountTotals totals;

    TotalsController(AccountTotals totals) {
        this.totals = totals;
    }

    // Parameters arrive as text and are checked in TotalsRequest, so each failure names exactly one parameter.
    @GetMapping("/totals")
    AccountTotals.Totals totals(
            @RequestParam(required = false) String accountId,
            @RequestParam(required = false) String accountType,
            @RequestParam(required = false) String occurredFrom,
            @RequestParam(required = false) String occurredTo) {
        return totals.totals(TotalsRequest.of(accountId, accountType, occurredFrom, occurredTo));
    }
}
