package com.soragae.jipge.global.crypto;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 소득·자산 암호화 설정. 값은 {@code jipge.sensitive-data.*}에 둔다.
 *
 * @param encryptionKey AES-256 키(32바이트)의 Base64 값. 바꾸거나 잃어버리면 이미 저장한 값을 읽을 수 없다.
 * @param developmentKeyAllowed 키가 없을 때 공개된 개발용 키를 쓸지. 로컬·테스트에서만 켠다.
 */
@ConfigurationProperties("jipge.sensitive-data")
public record SensitiveDataProperties(@Nullable String encryptionKey, boolean developmentKeyAllowed) {

	/** 키가 로그에 남지 않게 뺀다. */
	@Override
	public String toString() {
		return "SensitiveDataProperties[developmentKeyAllowed=" + this.developmentKeyAllowed + "]";
	}

}
