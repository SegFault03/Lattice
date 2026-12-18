package com.segfault03.ideadb.ui;

import com.segfault03.ideadb.model.CellValueConverter;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellValuePresentationTest {
    @Test void formatsOnlyCompleteValidJsonWithoutChangingRawValue() {
        String raw = " {\"items\":[1,{\"label\":\"a\\nb\"}],\"ok\":true} ";
        assertEquals(raw, CellValuePresentation.raw(raw));
        assertEquals("{\n  \"items\": [\n    1,\n    {\n      \"label\": \"a\\nb\"\n    }\n  ],\n  \"ok\": true\n}",
                CellValuePresentation.formatted(raw));
        for (String malformed : new String[]{"{\"value\":}", "[1,]", "{\"x\":1} trailing", "{\"x\":\"\\q\"}"})
            assertEquals(malformed, CellValuePresentation.formatted(malformed));
    }

    @Test void sqlSentinelsStayDistinctFromLiteralTextWhenEditing() {
        assertEquals("NULL", CellValuePresentation.raw(null));
        assertEquals("(Default)", CellValuePresentation.raw(RowDefaults.Value.USE_DEFAULT));
        assertEquals("", CellValuePresentation.editable(null));
        assertEquals("", CellValuePresentation.editable(RowDefaults.Value.USE_DEFAULT));
        assertEquals("NULL", CellValuePresentation.editable("NULL"));
        assertEquals("0x00FF", CellValuePresentation.raw(new byte[]{0, (byte) 0xFF}));
    }

    @Test void truncatedValuesShowPreviewWithNoticeAndCopyAsPreview() {
        TruncatedValue text = new TruncatedValue("abc", 3L * 1024 * 1024 + 100_000);
        assertEquals("abc", CellValuePresentation.raw(text));
        assertEquals("abc … (truncated, 3.1 Mi chars)", CellValuePresentation.abbreviated(text));
        assertEquals("abc … (truncated, 3.1 Mi chars)", text.toString());
        TruncatedValue bytes = new TruncatedValue(new byte[]{0, (byte) 0xFF}, 3L * 1024 * 1024 + 100_000);
        assertEquals("0x00FF", CellValuePresentation.raw(bytes));
        assertEquals("0x00FF … (truncated, 3.1 MiB)", CellValuePresentation.abbreviated(bytes));
    }

    @Test void truncatedValuesRefuseConversionToSql() {
        assertThrows(IllegalArgumentException.class, () -> CellValueConverter.convert(null, null, new TruncatedValue("a", 9)));
    }

    @Test void gridShowsBinaryAsAbbreviatedHex() {
        assertEquals("0x00FF", CellValuePresentation.abbreviated(new byte[]{0, (byte) 0xFF}));
        String shown = CellValuePresentation.abbreviated(new byte[100]);
        assertEquals(65, shown.length());
        assertEquals("0x" + "00".repeat(31) + "…", shown);
    }

    @Test void jsonProblemsNameLineColumnAndWhatWasExpected() {
        String missingComma = "{\n  \"theme\": \"light\"\n  \"tags\": []\n}";
        var problem = CellValuePresentation.jsonProblem(missingComma);
        assertEquals(3, problem.line()); assertEquals(3, problem.column());
        assertEquals(missingComma.indexOf("\"tags\""), problem.offset());
        assertEquals("Not valid JSON · line 3, column 3: expected , or }", problem.describe());
        assertEquals("unexpected text after the JSON value", CellValuePresentation.jsonProblem("{} x").message());
        assertEquals("string is never closed", CellValuePresentation.jsonProblem("[\"open").message());
        assertNull(CellValuePresentation.jsonProblem("{\"u\":\"\\u0434\",\"a\":[1,-2.5e3,true,null]}"));
        assertEquals("{\"a\":[1,\"b c\"]}", CellValuePresentation.compact("{\n  \"a\": [ 1, \"b c\" ]\n}"));
    }

    @Test void contentChoosesTheViewsAndTheGridNamesKnownBinaryFormats() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        byte[] gzip = {0x1F, (byte) 0x8B, 8, 0};
        assertEquals(new CellValuePresentation.Views(CellValuePresentation.View.IMAGE, CellValuePresentation.View.HEX), CellValuePresentation.views(png));
        assertEquals(new CellValuePresentation.Views(CellValuePresentation.View.HEX, CellValuePresentation.View.TEXT), CellValuePresentation.views(gzip));
        assertEquals(new CellValuePresentation.Views(CellValuePresentation.View.JSON, CellValuePresentation.View.TEXT), CellValuePresentation.views("[1]"));
        assertNull(CellValuePresentation.views("plain text"));
        assertEquals("PNG · 10 bytes", CellValuePresentation.abbreviated(png));
        assertEquals("gzip · 2.0 KB", CellValuePresentation.abbreviated(java.util.Arrays.copyOf(gzip, 2048)));
    }

    @Test void hexDumpsPairBytesKeepTheTextColumnAlignedAndStopAtTheLimit() {
        byte[] bytes = "Hello, binary\u0001".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        assertEquals("0000 4865 6C6C 6F2C 2062 Hello, b\n0008 696E 6172 7901      inary\u00B7",
                CellValuePresentation.hexDump(bytes, 8));
        String big = CellValuePresentation.hexDump(new byte[CellValuePresentation.HEX_DUMP_LIMIT + 10], 16);
        assertTrue(big.endsWith("\u2026 10 more bytes"));
    }
}
