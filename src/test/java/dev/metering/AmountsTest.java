package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AmountsTest {

    @Test
    void chargePartsOfTheWorkedExample() {
        assertThat(Amounts.chargePart(12500, new BigDecimal("2"))).isEqualByComparingTo("25");
        assertThat(Amounts.chargePart(3000, new BigDecimal("6"))).isEqualByComparingTo("18");
    }

    @Test
    void chargePartKeepsFractions() {
        assertThat(Amounts.chargePart(100, new BigDecimal("2"))).isEqualByComparingTo("0.2");
        assertThat(Amounts.chargePart(1, new BigDecimal("0.000001"))).isEqualByComparingTo("0.000000001");
    }

    @Test
    void tooManyDecimalPlacesIsRejected() {
        assertThatThrownBy(() -> Amounts.requirePlaces(new BigDecimal("0.1234567"), 6, "inputPer1000"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("inputPer1000");
    }

    @Test
    void trailingZerosDoNotCountAsDecimalPlaces() {
        Amounts.requirePlaces(new BigDecimal("1.500000000"), 6, "inputPer1000");
    }

    @Test
    void missingAmountIsRejected() {
        assertThatThrownBy(() -> Amounts.requirePlaces(null, 9, "amount"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void sameComparesValueNotScale() {
        assertThat(Amounts.same(new BigDecimal("1000"), new BigDecimal("1000.000000000"))).isTrue();
        assertThat(Amounts.same(new BigDecimal("40"), new BigDecimal("43"))).isFalse();
    }

    @Test
    void cleanStripsTrailingZerosWithoutScientificNotation() {
        assertThat(Amounts.clean(new BigDecimal("1000.000000000")).toPlainString()).isEqualTo("1000");
        assertThat(Amounts.clean(new BigDecimal("0.200000000")).toPlainString()).isEqualTo("0.2");
    }
}
