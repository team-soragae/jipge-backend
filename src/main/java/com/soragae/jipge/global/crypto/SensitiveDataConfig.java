package com.soragae.jipge.global.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 소득·자산 암호화 설정.
 *
 * <p>키({@code DATA_ENCRYPTION_KEY})가 없으면 서버가 시작되지 않는다. 로컬·테스트처럼
 * {@code jipge.sensitive-data.development-key-allowed}를 켠 경우에만 코드에 공개된 개발용 키를 쓴다. JWT 서명 키와 달리
 * 임시 키를 만들지 않는 이유는, 재시작할 때 키가 바뀌면 DB에 저장한 프로필과 대화를 다시 읽을 수 없기 때문이다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SensitiveDataProperties.class)
public class SensitiveDataConfig {

	private static final Logger log = LoggerFactory.getLogger(SensitiveDataConfig.class);

	/** 개발용 키를 만드는 문구. 공개된 값이므로 이 키로 암호화한 값은 보호되지 않는다. 합성 데이터에만 쓴다. */
	private static final String DEVELOPMENT_KEY_SEED = "jipge local development only";

	@Bean
	public SensitiveDataCipher sensitiveDataCipher(SensitiveDataProperties properties) {
		return new SensitiveDataCipher(dataKey(properties));
	}

	/** 환경 변수를 늘리지 않도록 같은 키에서 IP 전용 키를 만들어 쓴다. */
	@Bean
	public IpHasher ipHasher(SensitiveDataProperties properties) {
		return new IpHasher(dataKey(properties));
	}

	private static byte[] dataKey(SensitiveDataProperties properties) {
		if (StringUtils.hasText(properties.encryptionKey())) {
			return decode(properties.encryptionKey());
		}
		if (!properties.developmentKeyAllowed()) {
			throw new IllegalStateException("Data encryption key is not configured. Set DATA_ENCRYPTION_KEY "
					+ "(Base64 of 32 random bytes, see .env.example).");
		}
		log.warn("DATA_ENCRYPTION_KEY is not set. Using the public development key. Local and test use only.");
		return developmentKey();
	}

	/** 잘못된 값이 오류 메시지에 섞이지 않도록 원래 예외를 붙이지 않는다. */
	private static byte[] decode(String encryptionKey) {
		try {
			return Base64.getDecoder().decode(encryptionKey.strip());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("DATA_ENCRYPTION_KEY must be Base64 (see .env.example)");
		}
	}

	private static byte[] developmentKey() {
		try {
			return MessageDigest.getInstance("SHA-256").digest(DEVELOPMENT_KEY_SEED.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

}
