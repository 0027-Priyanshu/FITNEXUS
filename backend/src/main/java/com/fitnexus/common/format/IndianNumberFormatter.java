package com.fitnexus.common.format;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Formats monetary amounts in INR (₹) and quantities using the Indian numbering system
 * (lakhs and crores, e.g., {@code 1,25,000}, {@code ₹1.25 lakh}, {@code ₹2.50 crore}).
 *
 * <p>Strictly uses {@link BigDecimal} to avoid floating-point precision loss, and applies explicit
 * Indian 2-2-3 digit grouping because {@link java.text.DecimalFormat} only supports uniform
 * grouping sizes.</p>
 */
public final class IndianNumberFormatter {

    public static final String INR_SYMBOL = "₹";
    private static final BigDecimal ONE_LAKH = new BigDecimal("100000");
    private static final BigDecimal ONE_CRORE = new BigDecimal("10000000");

    private IndianNumberFormatter() {
    }

    /**
     * Formats an integer or decimal amount using Indian 2-2-3 digit grouping (e.g., {@code 1,25,000.00}).
     */
    public static String formatIndianNumber(BigDecimal value, int fractionDigits) {
        Objects.requireNonNull(value, "value must not be null");
        if (fractionDigits < 0) {
            throw new IllegalArgumentException("fractionDigits must be >= 0");
        }
        boolean negative = value.signum() < 0;
        BigDecimal scaled = value.abs().setScale(fractionDigits, RoundingMode.HALF_UP);
        String plain = scaled.toPlainString();

        int dotIndex = plain.indexOf('.');
        String integerPart = dotIndex >= 0 ? plain.substring(0, dotIndex) : plain;
        String fractionalPart = dotIndex >= 0 ? plain.substring(dotIndex) : "";

        String groupedInteger = groupIndianDigits(integerPart);
        return (negative ? "-" : "") + groupedInteger + fractionalPart;
    }

    private static String groupIndianDigits(String digits) {
        int len = digits.length();
        if (len <= 3) {
            return digits;
        }
        StringBuilder sb = new StringBuilder(len + len / 2);
        String lastThree = digits.substring(len - 3);
        int remaining = len - 3;
        for (int i = 0; i < remaining; i++) {
            sb.append(digits.charAt(i));
            int posFromRight = remaining - i - 1;
            if (posFromRight % 2 == 0) {
                sb.append(',');
            }
        }
        sb.append(lastThree);
        return sb.toString();
    }

    /**
     * Formats an INR monetary amount with ₹ prefix and Indian grouping (e.g., {@code ₹1,25,000.00}).
     */
    public static String formatInr(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount must not be null");
        boolean negative = amount.signum() < 0;
        BigDecimal abs = amount.abs();
        String formatted = formatIndianNumber(abs, 2);
        return negative ? "-" + INR_SYMBOL + formatted : INR_SYMBOL + formatted;
    }

    /**
     * Formats an INR amount in compact Indian units (lakhs / crores) for executive BI dashboards.
     */
    public static String formatInrCompact(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount must not be null");
        boolean negative = amount.signum() < 0;
        BigDecimal abs = amount.abs();
        String prefix = negative ? "-" + INR_SYMBOL : INR_SYMBOL;

        if (abs.compareTo(ONE_CRORE) >= 0) {
            BigDecimal crores = abs.divide(ONE_CRORE, 2, RoundingMode.HALF_UP);
            return prefix + crores.toPlainString() + " crore";
        }
        if (abs.compareTo(ONE_LAKH) >= 0) {
            BigDecimal lakhs = abs.divide(ONE_LAKH, 2, RoundingMode.HALF_UP);
            return prefix + lakhs.toPlainString() + " lakh";
        }
        return formatInr(amount);
    }
}
