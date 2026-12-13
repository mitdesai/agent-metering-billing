package dev.metering.api;

import dev.metering.ledger.Rate;
import dev.metering.ledger.RateService;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-02, for the Operator. Prices are tokens per 1,000 model tokens (decision D18). */
@RestController
public class RateController {

    record RateRequest(BigDecimal inputPer1000, BigDecimal outputPer1000) {
    }

    private final RateService rates;

    public RateController(RateService rates) {
        this.rates = rates;
    }

    @PostMapping("/models/{model}/rates")
    @ResponseStatus(HttpStatus.CREATED)
    Rate setRate(@PathVariable String model, @RequestBody RateRequest request) {
        return rates.setRate(model, request.inputPer1000(), request.outputPer1000());
    }

    /** Every rate the model has had, oldest first (invariant 7). */
    @GetMapping("/models/{model}/rates")
    List<Rate> history(@PathVariable String model) {
        return rates.history(model);
    }
}
