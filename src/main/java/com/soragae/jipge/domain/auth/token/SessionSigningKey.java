package com.soragae.jipge.domain.auth.token;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;

/**
 * 세션 JWT를 서명하는 RSA 키(RS256).
 *
 * <p>공개키는 JWK Set({@code GET /internal/v1/jwks})으로 FastAPI에 제공한다. 키 ID({@code kid})는 공개키의 JWK
 * 지문(RFC 7638)이라 같은 키에서는 항상 같다. 나중에 키를 교체할 때 FastAPI는 처음 보는 {@code kid}를 받으면 JWK Set을
 * 다시 받아 오면 된다.
 */
public final class SessionSigningKey {

	/** 허용하는 최소 RSA 키 길이(NIST 권고). */
	static final int MIN_KEY_SIZE = 2048;

	private final RSAKey rsaKey;

	private SessionSigningKey(RSAKey rsaKey) {
		this.rsaKey = rsaKey;
	}

	/**
	 * PKCS#8 형식의 RSA 개인키로 서명 키를 만든다.
	 *
	 * @param encodedPrivateKey PEM 전체({@code -----BEGIN PRIVATE KEY-----} 포함) 또는 머리글·줄바꿈을 뺀 Base64.
	 *        환경 변수에 한 줄로 넣을 수 있도록 {@code \n} 문자열도 줄바꿈으로 취급한다.
	 * @throws IllegalArgumentException 키를 읽을 수 없거나 RSA 개인키가 아니거나 {@value #MIN_KEY_SIZE}비트보다 짧을 때.
	 *         메시지에 키 내용은 넣지 않는다.
	 */
	public static SessionSigningKey fromPkcs8(String encodedPrivateKey) {
		String base64 = encodedPrivateKey.replace("-----BEGIN PRIVATE KEY-----", "")
			.replace("-----END PRIVATE KEY-----", "")
			.replace("\\n", "")
			.replaceAll("\\s", "");
		KeyFactory keyFactory;
		Object privateKey;
		try {
			keyFactory = KeyFactory.getInstance("RSA");
			privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			// 원인 메시지에 키 일부가 섞일 수 있어 예외 종류만 남긴다.
			throw new IllegalArgumentException("JWT private key is not a valid PKCS#8 RSA private key ("
					+ ex.getClass().getSimpleName() + "). A PKCS#1 key (BEGIN RSA PRIVATE KEY) must be converted with "
					+ "'openssl pkcs8 -topk8 -nocrypt'.");
		}
		if (!(privateKey instanceof RSAPrivateCrtKey rsaPrivateKey)) {
			throw new IllegalArgumentException("JWT private key must be an RSA private key with CRT parameters");
		}
		return of(publicKeyOf(keyFactory, rsaPrivateKey), rsaPrivateKey);
	}

	private static RSAPublicKey publicKeyOf(KeyFactory keyFactory, RSAPrivateCrtKey privateKey) {
		try {
			return (RSAPublicKey) keyFactory
				.generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalArgumentException("Failed to derive RSA public key from JWT private key");
		}
	}

	/** 서버 메모리에만 있는 임시 키를 만든다. 로컬·테스트 전용이다. */
	public static SessionSigningKey generate() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(MIN_KEY_SIZE);
			KeyPair keyPair = generator.generateKeyPair();
			return of((RSAPublicKey) keyPair.getPublic(), (RSAPrivateCrtKey) keyPair.getPrivate());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to generate RSA key pair", ex);
		}
	}

	private static SessionSigningKey of(RSAPublicKey publicKey, RSAPrivateCrtKey privateKey) {
		if (publicKey.getModulus().bitLength() < MIN_KEY_SIZE) {
			throw new IllegalArgumentException("JWT private key must be at least " + MIN_KEY_SIZE + " bits");
		}
		try {
			RSAKey rsaKey = new RSAKey.Builder(publicKey).privateKey(privateKey)
				.keyUse(KeyUse.SIGNATURE)
				.algorithm(JWSAlgorithm.RS256)
				.keyIDFromThumbprint()
				.build();
			return new SessionSigningKey(rsaKey);
		}
		catch (JOSEException ex) {
			throw new IllegalStateException("Failed to compute JWK thumbprint", ex);
		}
	}

	/** 키 ID. 세션 JWT 헤더의 {@code kid}다. */
	public String keyId() {
		return this.rsaKey.getKeyID();
	}

	public RSAPublicKey publicKey() {
		try {
			return this.rsaKey.toRSAPublicKey();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException("Failed to read RSA public key", ex);
		}
	}

	/** 서명에 쓸 개인키를 포함한 JWK Set. 서버 안에서만 쓰고 밖으로 내보내지 않는다. */
	JWKSet privateJwkSet() {
		return new JWKSet(this.rsaKey);
	}

	/**
	 * 개인키에서 용도별 대칭 키(256비트)를 파생한다. 개인키를 HMAC-SHA256 키로, 용도 문자열을 메시지로 쓴다.
	 *
	 * <p>서버 안에서만 쓰는 값을 암호화할 때 새 비밀 값(환경 변수)을 늘리지 않으려고 쓴다. 서버가 여러 대여도 같은
	 * 개인키를 쓰므로 같은 키가 나오고, 용도가 다르면 서로 다른 키가 나온다. 개인키를 바꾸면 파생 키도 바뀐다.
	 *
	 * @param purpose 키 용도. 용도마다 고유한 고정 문자열을 쓴다.
	 */
	public byte[] deriveKey(String purpose) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(this.rsaKey.toRSAPrivateKey().getEncoded(), "HmacSHA256"));
			return mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException | JOSEException ex) {
			throw new IllegalStateException("Failed to derive a key from the JWT private key", ex);
		}
	}

	/** 공개키만 담은 JWK Set의 JSON 객체({@code {"keys": [...]}}). */
	public Map<String, Object> publicJwkSetJson() {
		return new JWKSet(this.rsaKey.toPublicJWK()).toJSONObject();
	}

}
