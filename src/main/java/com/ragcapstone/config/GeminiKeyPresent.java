package com.ragcapstone.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Matches when {@code GEMINI_API_KEY} has text. The value is only read, never parsed or put into an
 * expression, so a key with quotes cannot break startup or end up in an error message.
 */
final class GeminiKeyPresent implements Condition {

  @Override
  public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
    return StringUtils.hasText(context.getEnvironment().getProperty("GEMINI_API_KEY"));
  }
}
