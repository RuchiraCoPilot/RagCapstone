package com.ragcapstone.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on scheduled jobs in app mode only. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("!mcp")
public class SchedulingConfig {}
