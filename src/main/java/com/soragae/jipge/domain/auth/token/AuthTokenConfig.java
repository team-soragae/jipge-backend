package com.soragae.jipge.domain.auth.token;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 회원 인증 토큰 설정. 세션 JWT 서명 키를 준비한다.
 *
 * <p>개인키({@code JWT_PRIVATE_KEY})가 없으면 서버가 시작되지 않는다. 로컬·테스트처럼
 * {@code jipge.auth.jwt.ephemeral-key-allowed}를 켠 경우에만 서버 메모리에 임시 키를 만든다. 임시 키는 재시작할 때마다
 * 바뀌므로 그때마다 기존 세션이 무효가 되고, FastAPI는 JWK Set을 다시 받아야 한다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
public class AuthTokenConfig {

	private static final Logger log = LoggerFactory.getLogger(AuthTokenConfig.class);

	@Bean
	public SessionSigningKey sessionSigningKey(AuthProperties properties) {
		AuthProperties.Jwt jwt = properties.jwt();
		if (StringUtils.hasText(jwt.privateKey())) {
			return SessionSigningKey.fromPkcs8(jwt.privateKey());
		}
		if (!jwt.ephemeralKeyAllowed()) {
			throw new IllegalStateException("JWT signing key is not configured. Set JWT_PRIVATE_KEY "
					+ "(PKCS#8 RSA private key, see .env.example).");
		}
		SessionSigningKey key = SessionSigningKey.generate();
		log.warn("JWT_PRIVATE_KEY is not set. Using an ephemeral signing key (kid={}); "
				+ "sessions are invalidated on restart. Local and test use only.", key.keyId());
		return key;
	}

}
