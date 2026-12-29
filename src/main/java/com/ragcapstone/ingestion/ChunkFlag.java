package com.ragcapstone.ingestion;

/** Why a chunk was flagged during screening. Flagged chunks are quarantined once storage exists. */
public enum ChunkFlag {
  INJECTION_PATTERN,
  INJECTION_DENSITY,
  BOUNDARY_INJECTION_PATTERN
}
