package com.ragcapstone.ingest;

import java.time.Duration;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** The real {@link Sleeper}. */
@Component
@Profile("!mcp")
public class ThreadSleeper implements Sleeper {

  @Override
  public void sleep(Duration duration) throws InterruptedException {
    Thread.sleep(duration);
  }
}
