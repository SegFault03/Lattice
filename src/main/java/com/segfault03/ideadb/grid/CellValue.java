package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.RowDefaults;

import java.util.Arrays;
import java.util.Objects;

/**
 * A grid cell: SQL NULL, the column's DEFAULT (new rows only), or a value, as loaded from JDBC or as text the user
 * typed. Swing, JDBC and drafts use {@code null} and {@link RowDefaults.Value#USE_DEFAULT} instead; {@link #of} and
 * {@link #toObject} convert at that boundary.
 */
public sealed interface CellValue permits CellValue.Marker, CellValue.Present {
    CellValue NULL = Marker.NULL;
    CellValue DEFAULT = Marker.DEFAULT;

    enum Marker implements CellValue { NULL, DEFAULT }

    /** A value that is neither NULL nor DEFAULT; arrays compare by content. */
    record Present(Object value) implements CellValue {
        public Present { Objects.requireNonNull(value); }
        @Override public boolean equals(Object other) { return other instanceof Present present && Objects.deepEquals(value, present.value); }
        @Override public int hashCode() { return Arrays.deepHashCode(new Object[] {value}); }
    }

    static CellValue of(Object value) {
        if (value == null) return NULL;
        if (value == RowDefaults.Value.USE_DEFAULT) return DEFAULT;
        return value instanceof CellValue cell ? cell : new Present(value);
    }

    default Object toObject() {
        return this == NULL ? null : this == DEFAULT ? RowDefaults.Value.USE_DEFAULT : ((Present) this).value();
    }
}
