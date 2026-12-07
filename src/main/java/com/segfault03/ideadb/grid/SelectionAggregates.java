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
 * count as cells and nothing else; NaN and infinite floats count as cells and distinct values, not as numbers.
 * Dates and date-times compare on one timeline (a date is its midnight); zoned instants and times of day are kinds of
 * their own, and a selection mixing kinds has no min or max. Distinct compares numbers by value (42 = 42.00).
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
    /** Display scale is capped so a long fraction (a double's 1e-7, a DECIMAL(38, 30)) cannot widen the footer. */
    static final int MAX_SCALE = 10;
    /**
     * Beyond these magnitudes the footer switches to scientific notation: past 40 integer digits (wider than any
     * DECIMAL(38) or a sum of BIGINTs, so keys and totals stay exact) or smaller than the capped scale can show.
     */
    private static final BigDecimal LARGE = new BigDecimal("1e40"), SMALL = new BigDecimal("1e-" + MAX_SCALE);
    private final Set<Object> distinct = new HashSet<>();
    private BigDecimal sum = BigDecimal.ZERO, minNumber, maxNumber;
    private int scale;
    /** The earliest and latest date-like values as loaded, and their kind and key on a common timeline. */
    private Object minOther, maxOther;
    @SuppressWarnings("rawtypes") private Comparable minKey, maxKey;
    private TemporalKind temporalKind;
    private boolean mixedTemporal;

    private enum TemporalKind { LOCAL, INSTANT, TIME }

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
        BigDecimal number = number(value);
        distinct.add(number != null ? number.stripTrailingZeros() : CellValue.of(value));
        if (number != null) {
            numbers++;
            sum = sum.add(number);
            scale = Math.max(scale, Math.max(0, number.scale()));
            if (minNumber == null || number.compareTo(minNumber) < 0) minNumber = number;
            if (maxNumber == null || number.compareTo(maxNumber) > 0) maxNumber = number;
        } else {
            TemporalKind kind = temporalKind(value);
            if (kind == null) return;
            if (temporalKind != null && temporalKind != kind) mixedTemporal = true;
            temporalKind = kind;
            if (mixedTemporal) return;
            Comparable key = temporalKey(value);
            if (minKey == null || key.compareTo(minKey) < 0) { minKey = key; minOther = value; }
            if (maxKey == null || key.compareTo(maxKey) > 0) { maxKey = key; maxOther = value; }
        }
    }

    private static TemporalKind temporalKind(Object value) {
        if (value instanceof java.sql.Time || value instanceof java.time.LocalTime || value instanceof java.time.OffsetTime) return TemporalKind.TIME;
        if (value instanceof java.time.Instant || value instanceof java.time.OffsetDateTime || value instanceof java.time.ZonedDateTime) return TemporalKind.INSTANT;
        if (value instanceof java.util.Date || value instanceof java.time.LocalDate || value instanceof java.time.LocalDateTime) return TemporalKind.LOCAL;
        return null;
    }

    /** A key that orders values of one kind: local dates and date-times as LocalDateTime, zoned ones as instants. */
    @SuppressWarnings("rawtypes")
    private static Comparable temporalKey(Object value) {
        return switch (value) {
            case java.sql.Timestamp timestamp -> timestamp.toLocalDateTime();
            case java.sql.Date date -> date.toLocalDate().atStartOfDay();
            case java.sql.Time time -> time.toLocalTime();
            case java.util.Date date -> new java.sql.Timestamp(date.getTime()).toLocalDateTime();
            case java.time.LocalDate date -> date.atStartOfDay();
            case java.time.OffsetDateTime dateTime -> dateTime.toInstant();
            case java.time.ZonedDateTime dateTime -> dateTime.toInstant();
            case java.time.OffsetTime time -> time.withOffsetSameInstant(java.time.ZoneOffset.UTC).toLocalTime();
            default -> (Comparable) value;
        };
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
            case MIN, MAX -> numbers > 0 || (minOther != null && !mixedTemporal);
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
            case SUM -> plain(sum, scale);
            case AVERAGE -> plain(average(), averageScale());
            case MIN -> numbers > 0 ? plain(minNumber, scale) : temporal(minOther);
            case MAX -> numbers > 0 ? plain(maxNumber, scale) : temporal(maxOther);
        };
    }

    /**
     * The footer's one aggregate: {@code preferred} when it applies; otherwise the range of a date selection, or the
     * sum of a numeric one, or the distinct count.
     */
    public Readout readout(Kind preferred) {
        if (applies(preferred)) return new Readout(preferred.label(), text(preferred), copyText(preferred));
        if (numbers > 0) return new Readout(Kind.SUM.label(), text(Kind.SUM), copyText(Kind.SUM));
        if (applies(Kind.MIN)) {
            String range = temporal(minOther) + " – " + temporal(maxOther);
            return new Readout("Range", range, range);
        }
        return new Readout(Kind.DISTINCT.label(), text(Kind.DISTINCT), copyText(Kind.DISTINCT));
    }

    /** Averages keep the column's scale, and at least two places so integer columns still show a fraction. */
    private int averageScale() { return Math.min(MAX_SCALE, Math.max(scale, 2)); }

    private BigDecimal average() { return sum.divide(BigDecimal.valueOf(numbers), averageScale(), RoundingMode.HALF_UP); }

    private static String grouped(long value) { return format(0).format(value); }

    /** Grouped at {@code scale} (capped); magnitudes past {@link #LARGE} or under {@link #SMALL} in scientific notation. */
    private static String decimal(BigDecimal value, int scale) {
        if (scientific(value)) return new DecimalFormat("0.######E0", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
        int shown = Math.min(scale, MAX_SCALE);
        return format(shown).format(value.setScale(shown, RoundingMode.HALF_UP));
    }

    /** As copied: plain digits, or the exact value in scientific notation when it is out of the footer's range. */
    private static String plain(BigDecimal value, int scale) {
        if (scientific(value)) return value.stripTrailingZeros().toString();
        return value.setScale(Math.min(scale, MAX_SCALE), RoundingMode.HALF_UP).toPlainString();
    }

    private static boolean scientific(BigDecimal value) {
        BigDecimal magnitude = value.abs();
        return magnitude.compareTo(LARGE) >= 0 || (magnitude.signum() != 0 && magnitude.compareTo(SMALL) < 0);
    }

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
