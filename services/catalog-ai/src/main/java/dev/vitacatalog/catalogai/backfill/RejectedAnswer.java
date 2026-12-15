package dev.vitacatalog.catalogai.backfill;

/** An answer of Claude that failed a check, without its value. Stored as JSON. */
record RejectedAnswer(String attributeCode, String reason) {

}
