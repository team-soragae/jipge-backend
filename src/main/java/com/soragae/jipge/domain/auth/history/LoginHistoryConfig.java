package com.soragae.jipge.domain.auth.history;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 로그인 기록 설정. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LoginHistoryProperties.class)
public class LoginHistoryConfig {

}
