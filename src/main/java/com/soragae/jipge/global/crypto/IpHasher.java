package com.soragae.jipge.global.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 사용자 IP를 비밀 키를 쓰는 HMAC-SHA256으로 바꾼다. 같은 IP는 항상 같은 값(16진수 64자)이 된다.
 *
 * <p>IPv4 주소는 약 43억 개뿐이라 키 없는 해시는 모두 대입해 원래 주소를 찾을 수 있다. 키는 소득·자산 암호화 키에서 IP
 * 전용으로 하나 만들어 쓴다. 키가 함께 유출되면 되돌릴 수 있으므로 해시한 값도 익명 정보로 다루지 않는다.
 */
public class IpHasher {

	private static final String ALGORITHM = "HmacSHA256";

	/** 키의 용도. 바꾸면 이미 저장한 값과 비교할 수 없다. */
	private static final String KEY_PURPOSE = "jipge/ip-hash/v1";

	private final SecretKeySpec key;

	/** @param dataKey 소득·자산 암호화 키. 그대로 쓰지 않고 IP 전용 키를 만드는 데만 쓴다. */
	public IpHasher(byte[] dataKey) {
		this.key = new SecretKeySpec(hmac(new SecretKeySpec(dataKey, ALGORITHM), KEY_PURPOSE), ALGORITHM);
	}

	public String hash(String ip) {
		return HexFormat.of().formatHex(hmac(this.key, ip.strip().toLowerCase(Locale.ROOT)));
	}

	private static byte[] hmac(SecretKeySpec key, String value) {
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(key);
			return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("HmacSHA256 is not available", ex);
		}
	}

}
