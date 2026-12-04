package com.segfault03.ideadb.model;

/** A column of another table whose foreign key points at {@code referencedColumn} of the table being looked at. */
public record ReferencingColumn(String namespace, String table, String column, String referencedColumn) {}
