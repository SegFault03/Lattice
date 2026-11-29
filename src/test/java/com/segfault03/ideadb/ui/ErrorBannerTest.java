package com.segfault03.ideadb.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ErrorBannerTest {
    @Test
    void reasonDropsTheStatementEchoAndLaterLines() {
        assertEquals("object name already exists: customers",
                ErrorBanner.reason("\nobject name already exists: customers in statement [CREATE TABLE \"PUBLIC\".\"customers\" (\n  \"id\" INT)]\nmore"));
    }

    @Test
    void reasonKeepsMessagesWithoutAnEcho() {
        assertEquals("Communications link failure", ErrorBanner.reason("Communications link failure\n\nThe last packet was sent 0 ms ago."));
    }
}
