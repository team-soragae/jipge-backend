package com.soragae.jipge.domain.guest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 비회원 세션·사용량 제한 설정. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GuestProperties.class)
public class GuestConfig {

}
