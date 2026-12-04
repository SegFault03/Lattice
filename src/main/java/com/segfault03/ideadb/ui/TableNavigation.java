package com.segfault03.ideadb.ui;

/**
 * A jump into a table from a foreign key: the table opens filtered by {@code where}, and the loaded rows whose
 * {@code column} shows one of {@code values} arrive selected and tinted.
 *
 * @param origin   the row the jump came from, for the footer ("orders 5012 · customer_id = 1005")
 * @param missing  when the jump expects a row and none matches, the banner's sentence naming the dangling row; null when
 *                 an empty result is an answer (rows that reference a row)
 * @param back     returns to the row the jump came from
 */
public record TableNavigation(String where, String column, java.util.Set<String> values, String origin, String missing, Runnable back) {}
