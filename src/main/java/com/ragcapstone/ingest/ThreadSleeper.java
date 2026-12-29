package com.ragcapstone.ingest;

import java.time.Duration;
import org.springframework.stereotype.Component;

/** The real {@link Sleeper}. */
@Component
public class ThreadSleeper implements Sleeper {

  @Override
  public void sleep(Duration duration) throws InterruptedException {
    Thread.sleep(duration);
  }
}
