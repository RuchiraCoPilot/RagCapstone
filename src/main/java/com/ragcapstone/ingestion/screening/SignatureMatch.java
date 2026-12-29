package com.ragcapstone.ingestion.screening;

/** One signature hit; carries no matched text, only its category, ID and token length. */
public record SignatureMatch(String category, String signatureId, int matchedTokenCount) {}
