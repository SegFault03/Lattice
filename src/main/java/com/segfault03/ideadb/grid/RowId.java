package com.segfault03.ideadb.grid;

/** Identifies a row for as long as it is on the page, so staged changes survive deletes and reordering. */
public record RowId(long value) {}
