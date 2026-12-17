package com.paylink.paylink.billers.electrocoV2.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests of the exact EGP <-> piaster conversion. */
class ElectroCoPiastersTest {

    private static void assertInvalid(BigDecimal egp) {
        assertThatThrownBy(() -> ElectroCoPiasters.toPiasters(egp))
                .isInstanceOfSatisfying(ElectroCoV2Exception.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_AMOUNT");
                });
    }

    @Test
    void threeHundredFiftyEgp_is35000Piasters() {
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("350.00"))).isEqualTo(35_000L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("350"))).isEqualTo(35_000L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("350.000"))).isEqualTo(35_000L);
    }

    @Test
    void otherAmounts_convertExactly() {
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("0.01"))).isEqualTo(1L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("0.30"))).isEqualTo(30L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("89.50"))).isEqualTo(8_950L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("1250.75"))).isEqualTo(125_075L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("10000.00"))).isEqualTo(1_000_000L);
        assertThat(ElectroCoPiasters.toPiasters(new BigDecimal("2.50"))).isEqualTo(250L);
    }

    @Test
    void invalidAmounts_areRejected() {
        assertInvalid(null);
        assertInvalid(BigDecimal.ZERO);
        assertInvalid(new BigDecimal("-5.00"));
        assertInvalid(new BigDecimal("10.005"));
        assertInvalid(new BigDecimal("0.001"));
        assertInvalid(new BigDecimal("99999999999999999999.00"));
    }

    @Test
    void piastersToEgp_hasTwoDecimalPlaces() {
        assertThat(ElectroCoPiasters.toEgp(35_000L)).isEqualTo(new BigDecimal("350.00"));
        assertThat(ElectroCoPiasters.toEgp(35_000L).scale()).isEqualTo(2);
        assertThat(ElectroCoPiasters.toEgp(1L)).isEqualTo(new BigDecimal("0.01"));
        assertThat(ElectroCoPiasters.toEgp(125_075L)).isEqualTo(new BigDecimal("1250.75"));
        assertThat(ElectroCoPiasters.toEgp(0L)).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void missingPiasterAmount_isInvalidBillerResponse() {
        assertThatThrownBy(() -> ElectroCoPiasters.toEgp(null))
                .isInstanceOfSatisfying(ElectroCoV2Exception.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_BILLER_RESPONSE");
                });
    }

    @Test
    void roundTrip_isLossless() {
        for (String egp : new String[] {"0.01", "0.99", "5.00", "350.00", "1250.75", "9999.99", "10000.00"}) {
            BigDecimal original = new BigDecimal(egp);
            assertThat(ElectroCoPiasters.toEgp(ElectroCoPiasters.toPiasters(original))).isEqualByComparingTo(original);
        }
    }
}
