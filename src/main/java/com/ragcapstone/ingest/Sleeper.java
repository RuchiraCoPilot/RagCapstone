package com.ragcapstone.ingest;

import java.time.Duration;

/** Waits between retries; a seam so tests never sleep. */
public interface Sleeper {

  void sleep(Duration duration) throws InterruptedException;
}
