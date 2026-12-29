package com.ragcapstone.support;

import com.ragcapstone.ingest.Sleeper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A {@link Sleeper} that records the delays it was asked for and never waits. */
public class RecordingSleeper implements Sleeper {

  private final List<Duration> delays = Collections.synchronizedList(new ArrayList<>());

  @Override
  public void sleep(Duration duration) {
    delays.add(duration);
  }

  public List<Duration> delays() {
    return List.copyOf(delays);
  }

  public void reset() {
    delays.clear();
  }
}
