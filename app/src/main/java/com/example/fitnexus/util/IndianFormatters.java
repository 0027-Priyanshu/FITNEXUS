package com.example.fitnexus.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Indian locale formatting helpers for INR (₹), 2-2-3 digit grouping,
 * compact lakhs/crores, percentages, and Asia/Kolkata (IST) DD/MM/YYYY dates.
 */
public final class IndianFormatters {

    public static final String INR_SYMBOL = "₹";
    public static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    public static final DateTimeFormatter IST_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH);
    public static final DateTimeFormatter ISO_DATE_FORMAT =
            DateTimeFormatter.ISO_LOCAL_DATE;
    public static final DateTimeFormatter SHORT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH);
    public static final DateTimeFormatter IST_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'IST'", Locale.ENGLISH);

    private static final BigDecimal ONE_THOUSAND = new BigDecimal("1000");
    private static final BigDecimal ONE_LAKH = new BigDecimal("100000");
    private static final BigDecimal ONE_CRORE = new BigDecimal("10000000");

    private IndianFormatters() {}

    public static LocalDate todayIst() {
        return LocalDate.now(IST_ZONE);
    }

    public static String formatDateIst(LocalDate date) {
        if (date == null) {
            return "--/--/----";
        }
        return date.format(IST_DATE_FORMAT);
    }

    public static String formatIsoDate(LocalDate date) {
        if (date == null) {
            return "";
        }
        return date.format(ISO_DATE_FORMAT);
    }

    public static String formatDateRangeIst(LocalDate startDate, LocalDate endDate) {
        return formatDateIst(startDate) + " – " + formatDateIst(endDate);
    }

    public static String formatNowIst() {
        return Instant.now().atZone(IST_ZONE).format(IST_TIMESTAMP_FORMAT);
    }

    public static String formatIndianNumber(BigDecimal value, int fractionDigits) {
        if (value == null) {
            value = BigDecimal.ZERO;
        }
        if (fractionDigits < 0) {
            throw new IllegalArgumentException("fractionDigits must be >= 0");
        }
        boolean negative = value.signum() < 0;
        BigDecimal scaled = value.abs().setScale(fractionDigits, RoundingMode.HALF_UP);
        String plain = scaled.toPlainString();

        int dotIndex = plain.indexOf('.');
        String integerPart = dotIndex >= 0 ? plain.substring(0, dotIndex) : plain;
        String fractionalPart = dotIndex >= 0 ? plain.substring(dotIndex) : "";

        return (negative ? "-" : "") + groupIndianDigits(integerPart) + fractionalPart;
    }

    public static String formatIndianInteger(long value) {
        return formatIndianNumber(BigDecimal.valueOf(value), 0);
    }

    public static String formatSignedIndianInteger(long value) {
        if (value > 0) {
            return "+" + formatIndianInteger(value);
        }
        return formatIndianInteger(value);
    }

    public static String formatInr(BigDecimal amount) {
        if (amount == null) {
            return INR_SYMBOL + "0.00";
        }
        boolean negative = amount.signum() < 0;
        String formatted = formatIndianNumber(amount.abs(), 2);
        return (negative ? "-" : "") + INR_SYMBOL + formatted;
    }

    public static String formatInrCompact(BigDecimal amount) {
        if (amount == null) {
            return INR_SYMBOL + "0.00";
        }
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

    public static String formatAxisInr(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            return INR_SYMBOL + "0";
        }
        BigDecimal abs = amount.abs();
        String sign = amount.signum() < 0 ? "-" : "";
        if (abs.compareTo(ONE_CRORE) >= 0) {
            return sign + INR_SYMBOL + abs.divide(ONE_CRORE, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "Cr";
        }
        if (abs.compareTo(ONE_LAKH) >= 0) {
            return sign + INR_SYMBOL + abs.divide(ONE_LAKH, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "L";
        }
        if (abs.compareTo(ONE_THOUSAND) >= 0) {
            return sign + INR_SYMBOL + abs.divide(ONE_THOUSAND, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "K";
        }
        return sign + INR_SYMBOL + abs.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    public static String formatPercentage(BigDecimal pct) {
        if (pct == null) {
            return "0.00%";
        }
        return pct.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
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
}
