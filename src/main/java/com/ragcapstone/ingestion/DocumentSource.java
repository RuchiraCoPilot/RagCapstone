package com.ragcapstone.ingestion;

import org.springframework.core.io.Resource;

/** One file handed to the batch: its name (for messages and citations) and its bytes. */
public record DocumentSource(String name, Resource content) {}
