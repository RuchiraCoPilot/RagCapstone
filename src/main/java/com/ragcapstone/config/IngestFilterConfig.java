package com.ragcapstone.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.web.IngestAuthFilter;
import com.ragcapstone.web.RateLimiter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;

/** Puts the API key filter in front of the upload endpoint, right after the request ID filter. */
@Configuration(proxyBeanMethods = false)
@Profile("!mcp")
public class IngestFilterConfig {

  @Bean
  FilterRegistrationBean<IngestAuthFilter> ingestAuthFilter(
      IngestProperties props,
      @Qualifier("ipRateLimiter") RateLimiter ipLimiter,
      @Qualifier("keyRateLimiter") RateLimiter keyLimiter,
      ObjectMapper mapper) {
    FilterRegistrationBean<IngestAuthFilter> registration =
        new FilterRegistrationBean<>(new IngestAuthFilter(props, ipLimiter, keyLimiter, mapper));
    registration.addUrlPatterns("/api/ingest", "/api/ingest/*");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    return registration;
  }
}
