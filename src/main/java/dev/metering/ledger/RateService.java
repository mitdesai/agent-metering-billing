package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** FR-02: set a model's rate. A change is a new rate; earlier rates are kept (invariant 7, decision D17). */
@Service
public class RateService {

    private final RateRepository rates;

    public RateService(RateRepository rates) {
        this.rates = rates;
    }

    public Rate setRate(String model, BigDecimal inputPer1000, BigDecimal outputPer1000) {
        Ids.require(model, "model");
        requireValidPrice(inputPer1000, "inputPer1000");
        requireValidPrice(outputPer1000, "outputPer1000");
        Rate rate = rates.insert(model, inputPer1000, outputPer1000, Clock.now());
        return clean(rate);
    }

    public Optional<Rate> current(String model) {
        return rates.current(model);
    }

    public List<Rate> history(String model) {
        Ids.require(model, "model");
        List<Rate> cleaned = new ArrayList<>();
        for (Rate rate : rates.history(model)) {
            cleaned.add(clean(rate));
        }
        return cleaned;
    }

    private static void requireValidPrice(BigDecimal price, String field) {
        Amounts.requirePlaces(price, Amounts.RATE_PLACES, field);
        if (price.signum() < 0) {
            throw new InvalidRequestException(field + " cannot be negative.");
        }
    }

    private static Rate clean(Rate rate) {
        return new Rate(rate.id(), rate.model(), Amounts.clean(rate.inputPer1000()),
                Amounts.clean(rate.outputPer1000()), rate.effectiveFrom());
    }
}
