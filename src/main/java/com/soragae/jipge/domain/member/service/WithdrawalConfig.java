package com.soragae.jipge.domain.member.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 외부 테스트 전용 탈퇴 설정. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WithdrawalProperties.class)
public class WithdrawalConfig {

}
