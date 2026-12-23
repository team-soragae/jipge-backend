package com.soragae.jipge.global.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

/** 소득·자산 암호화와 키 설정을 검증한다. */
class SensitiveDataCipherTest {

	private static final byte[] PLAINTEXT = "2500000".getBytes(StandardCharsets.UTF_8);

	private final SensitiveDataCipher cipher = new SensitiveDataCipher(key((byte) 1));

	@Test
	void 암호화한_값은_원문이_드러나지_않고_매번_다르며_되돌릴_수_있다() {
		byte[] first = cipher.encrypt(PLAINTEXT, "income");
		byte[] second = cipher.encrypt(PLAINTEXT, "income");

		assertThat(first).isNotEqualTo(second);
		assertThat(new String(first, StandardCharsets.ISO_8859_1)).doesNotContain("2500000");
		assertThat(cipher.decrypt(first, "income")).isEqualTo(PLAINTEXT);
		assertThat(cipher.decrypt(second, "income")).isEqualTo(PLAINTEXT);
	}

	@Test
	void 저장_위치나_키가_다르거나_값이_바뀌면_복호화하지_않는다() {
		byte[] encrypted = cipher.encrypt(PLAINTEXT, "income");
		byte[] tampered = encrypted.clone();
		tampered[tampered.length - 1] ^= 1;

		assertThatThrownBy(() -> cipher.decrypt(encrypted, "assets")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new SensitiveDataCipher(key((byte) 2)).decrypt(encrypted, "income"))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> cipher.decrypt(tampered, "income")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> cipher.decrypt(new byte[3], "income")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void 키가_없으면_개발용_키를_허용한_환경에서만_만들어진다() {
		SensitiveDataConfig config = new SensitiveDataConfig();

		assertThatThrownBy(() -> config.sensitiveDataCipher(new SensitiveDataProperties("", false)))
			.hasMessageContaining("DATA_ENCRYPTION_KEY");
		// 재시작해도 같은 키여야 저장한 값을 읽을 수 있다
		byte[] encrypted = config.sensitiveDataCipher(new SensitiveDataProperties(null, true))
			.encrypt(PLAINTEXT, "income");
		assertThat(config.sensitiveDataCipher(new SensitiveDataProperties("", true)).decrypt(encrypted, "income"))
			.isEqualTo(PLAINTEXT);
	}

	@Test
	void 키_형식이_틀리면_실패하고_오류와_문자열에_키가_드러나지_않는다() {
		SensitiveDataConfig config = new SensitiveDataConfig();
		String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

		assertThatThrownBy(() -> config.sensitiveDataCipher(new SensitiveDataProperties(shortKey, true)))
			.hasMessageContaining("32 bytes")
			.hasMessageNotContaining(shortKey);
		assertThatThrownBy(() -> config.sensitiveDataCipher(new SensitiveDataProperties("not base64!", true)))
			.hasMessageContaining("Base64")
			.hasMessageNotContaining("not base64!")
			.hasNoCause();
		assertThat(new SensitiveDataProperties(shortKey, false).toString()).doesNotContain(shortKey);
	}

	private static byte[] key(byte value) {
		byte[] key = new byte[SensitiveDataCipher.KEY_BYTES];
		Arrays.fill(key, value);
		return key;
	}

}
