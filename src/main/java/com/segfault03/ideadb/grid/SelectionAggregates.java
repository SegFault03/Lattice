package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Count, NULL count, distinct, sum, average, min and max over the selected cells as the grid shows them, staged edits
 * included. Like SQL aggregates: NULL is counted apart and skipped by the others; sum and average use numeric cells
 * only; min and max use numbers, or dates when the selection holds no numbers; text gets distinct. DEFAULT markers
 * count as cells and nothing else.
 */
public final class SelectionAggregates {
    public enum Kind {
        COUNT("Count"), NULL_COUNT("NULL Count"), DISTINCT("Distinct"), SUM("Sum"), AVERAGE("Average"), MIN("Min"), MAX("Max");

        private final String label;
        Kind(String label) { this.label = label; }
        public String label() { return label; }
    }

    /** What the footer shows: a label, the value as displayed, and the value as copied. */
    public record Readout(String label, String text, String copyText) {}

    private int cells, nulls, numbers;
    private final Set<CellValue> distinct = new HashSet<>();
    private BigDecimal sum = BigDecimal.ZERO, minNumber, maxNumber;
    private int scale;
    @SuppressWarnings("rawtypes") private Comparable minOther, maxOther;

    public static SelectionAggregates of(Iterable<?> values) {
        SelectionAggregates aggregates = new SelectionAggregates();
        for (Object value : values) aggregates.add(value);
        return aggregates;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void add(Object value) {
        cells++;
        if (value == null) { nulls++; return; }
        if (value == RowDefaults.Value.USE_DEFAULT) return;
        distinct.add(CellValue.of(value));
        BigDecimal number = number(value);
        if (number != null) {
            numbers++;
            sum = sum.add(number);
            scale = Math.max(scale, Math.max(0, number.scale()));
            if (minNumber == null || number.compareTo(minNumber) < 0) minNumber = number;
            if (maxNumber == null || number.compareTo(maxNumber) > 0) maxNumber = number;
        } else if (value instanceof java.util.Date || value instanceof java.time.temporal.Temporal) {
            Comparable comparable = (Comparable) value;
            try {
                if (minOther == null || comparable.compareTo(minOther) < 0) minOther = comparable;
                if (maxOther == null || comparable.compareTo(maxOther) > 0) maxOther = comparable;
            } catch (ClassCastException mixedKinds) { /* dates and times of different kinds have no common order */ }
        }
    }

    private static BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof BigInteger integer) return new BigDecimal(integer);
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) return BigDecimal.valueOf(((Number) value).longValue());
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            return Double.isFinite(d) ? new BigDecimal(value.toString()) : null;
        }
        return null;
    }

    public int cells() { return cells; }

    /** Whether {@code kind} has a value for this selection. */
    public boolean applies(Kind kind) {
        return switch (kind) {
            case COUNT, NULL_COUNT, DISTINCT -> true;
            case SUM, AVERAGE -> numbers > 0;
            case MIN, MAX -> numbers > 0 || minOther != null;
        };
    }

    /** {@code kind} as displayed, or an en dash when it does not apply. */
    public String text(Kind kind) {
        if (!applies(kind)) return "–";
        return switch (kind) {
            case COUNT -> grouped(cells);
            case NULL_COUNT -> grouped(nulls);
            case DISTINCT -> grouped(distinct.size());
            case SUM -> decimal(sum, scale);
            case AVERAGE -> decimal(average(), averageScale());
            case MIN -> numbers > 0 ? decimal(minNumber, scale) : temporal(minOther);
            case MAX -> numbers > 0 ? decimal(maxNumber, scale) : temporal(maxOther);
        };
    }

    /** {@code kind} as copied: no grouping separators; null when it does not apply. */
    public String copyText(Kind kind) {
        if (!applies(kind)) return null;
        return switch (kind) {
            case COUNT -> String.valueOf(cells);
            case NULL_COUNT -> String.valueOf(nulls);
            case DISTINCT -> String.valueOf(distinct.size());
            case SUM -> sum.setScale(scale, RoundingMode.HALF_UP).toPlainString();
            case AVERAGE -> average().toPlainString();
            case MIN -> numbers > 0 ? minNumber.setScale(scale, RoundingMode.HALF_UP).toPlainString() : temporal(minOther);
            case MAX -> numbers > 0 ? maxNumber.setScale(scale, RoundingMode.HALF_UP).toPlainString() : temporal(maxOther);
        };
    }

    /**
     * The footer's one aggregate: {@code preferred} when it applies; otherwise the range of a date selection, or the
     * sum of a numeric one, or the distinct count.
     */
    public Readout readout(Kind preferred) {
        if (applies(preferred)) return new Readout(preferred.label(), text(preferred), copyText(preferred));
        if (numbers > 0) return new Readout(Kind.SUM.label(), text(Kind.SUM), copyText(Kind.SUM));
        if (minOther != null) {
            String range = temporal(minOther) + " – " + temporal(maxOther);
            return new Readout("Range", range, range);
        }
        return new Readout(Kind.DISTINCT.label(), text(Kind.DISTINCT), copyText(Kind.DISTINCT));
    }

    /** Averages keep the column's scale, and at least two places so integer columns still show a fraction. */
    private int averageScale() { return Math.max(scale, 2); }

    private BigDecimal average() { return sum.divide(BigDecimal.valueOf(numbers), averageScale(), RoundingMode.HALF_UP); }

    private static String grouped(long value) { return format(0).format(value); }

    private static String decimal(BigDecimal value, int scale) { return format(scale).format(value.setScale(scale, RoundingMode.HALF_UP)); }

    private static DecimalFormat format(int scale) {
        DecimalFormat format = new DecimalFormat(scale == 0 ? "#,##0" : "#,##0." + "0".repeat(scale), DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setParseBigDecimal(true);
        return format;
    }

    /** JDBC timestamps print a trailing ".0" when they have no fraction; the grid hides it, and so do we. */
    private static String temporal(Object value) {
        String text = String.valueOf(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }
}
