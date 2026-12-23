package com.soragae.jipge.domain.auth.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 내부 API 토큰 검사 설정. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(InternalApiProperties.class)
public class InternalApiConfig {

	private static final Logger log = LoggerFactory.getLogger(InternalApiConfig.class);

	@Bean
	public ServiceTokenVerifier serviceTokenVerifier(InternalApiProperties properties) {
		if (!properties.enforced()) {
			log.warn("Internal API token checks are disabled. Local and test use only.");
		}
		return new ServiceTokenVerifier(properties);
	}

}
