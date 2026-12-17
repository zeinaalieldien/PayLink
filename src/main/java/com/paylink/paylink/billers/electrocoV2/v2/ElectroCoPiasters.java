package com.paylink.paylink.billers.electrocoV2.v2;

import java.math.BigDecimal;
import org.springframework.http.HttpStatus;

/**
 * Exact EGP <-> piaster conversion for ElectroCo API v2 (1 EGP = 100 piasters). BigDecimal only, never floating point.
 */
public final class ElectroCoPiasters {

    private ElectroCoPiasters() {
    }

    /** 350.00 EGP -> 35000. Rejects null, zero, negative, more than 2 decimal places, and values too large for a long. */
    public static long toPiasters(BigDecimal egp) {
        if (egp == null || egp.signum() <= 0) {
            throw invalid("Amount must be greater than zero");
        }
        BigDecimal piasters = egp.movePointRight(2);
        if (piasters.stripTrailingZeros().scale() > 0) {
            throw invalid("Amount must have at most 2 decimal places");
        }
        try {
            return piasters.longValueExact();
        } catch (ArithmeticException e) {
            throw invalid("Amount is too large");
        }
    }

    /** 35000 -> 350.00 EGP (always 2 decimal places). Rejects null. */
    public static BigDecimal toEgp(Long piasters) {
        if (piasters == null) {
            throw new ElectroCoV2Exception(HttpStatus.BAD_GATEWAY, "INVALID_BILLER_RESPONSE",
                    "ElectroCo response is missing an amount");
        }
        return BigDecimal.valueOf(piasters, 2);
    }

    private static ElectroCoV2Exception invalid(String message) {
        return new ElectroCoV2Exception(HttpStatus.BAD_REQUEST, "INVALID_AMOUNT", message);
    }
}
