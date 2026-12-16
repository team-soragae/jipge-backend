package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * {@link SessionSigningKey}가 환경 변수로 받은 개인키를 여러 형식으로 읽고, 공개키만 내보내는지 검증한다.
 */
class SessionSigningKeyTest {

	@Test
	void 머리글_없는_Base64_한_줄과_PEM에서_같은_키를_읽는다() throws Exception {
		// given
		String base64 = pkcs8Base64(2048);
		String pem = "-----BEGIN PRIVATE KEY-----\n" + base64.replaceAll("(.{64})", "$1\n")
				+ "\n-----END PRIVATE KEY-----\n";
		String escapedPem = pem.replace("\n", "\\n");

		// when
		SessionSigningKey fromBase64 = SessionSigningKey.fromPkcs8(base64);
		SessionSigningKey fromPem = SessionSigningKey.fromPkcs8(pem);
		SessionSigningKey fromEscapedPem = SessionSigningKey.fromPkcs8(escapedPem);

		// then: 키 ID는 공개키 지문이라 같은 키면 같다
		assertThat(fromPem.keyId()).isEqualTo(fromBase64.keyId());
		assertThat(fromEscapedPem.keyId()).isEqualTo(fromBase64.keyId());
	}

	@Test
	void 공개_JWK_Set에는_개인키_값이_없다() {
		// given
		SessionSigningKey key = SessionSigningKey.generate();

		// when
		Map<String, Object> jwkSet = key.publicJwkSetJson();

		// then
		@SuppressWarnings("unchecked")
		Map<String, Object> jwk = ((List<Map<String, Object>>) jwkSet.get("keys")).get(0);
		assertThat(jwk).containsEntry("kty", "RSA")
			.containsEntry("use", "sig")
			.containsEntry("alg", "RS256")
			.containsEntry("kid", key.keyId())
			.containsKeys("n", "e")
			.doesNotContainKeys("d", "p", "q", "dp", "dq", "qi");
	}

	@Test
	void 읽을_수_없는_키는_내용을_드러내지_않고_거부한다() {
		assertThatThrownBy(() -> SessionSigningKey.fromPkcs8("not-a-secret-key"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageNotContaining("not-a-secret-key");
	}

	@Test
	void 길이가_2048비트보다_짧은_키는_거부한다() throws Exception {
		assertThatThrownBy(() -> SessionSigningKey.fromPkcs8(pkcs8Base64(1024)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("2048");
	}

	private static String pkcs8Base64(int keySize) throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(keySize);
		return Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
	}

}
