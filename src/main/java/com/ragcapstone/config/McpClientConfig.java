package com.ragcapstone.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Settings of the MCP tool that talks to the running app. */
@Configuration(proxyBeanMethods = false)
@Profile("mcp")
@EnableConfigurationProperties(McpProperties.class)
public class McpClientConfig {}
