package com.soragae.jipge.global.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.util.Assert;

/**
 * DB에 저장하는 소득·자산을 AES-256-GCM으로 암호화한다(REQ-008, D-11).
 *
 * <pre>저장 형식: 형식 버전(1바이트) | IV(12바이트) | 암호문과 인증 태그(16바이트)</pre>
 *
 * <ul>
 *   <li>암호화할 때마다 IV를 새로 만든다. 그래서 같은 값도 매번 다르게 저장되며, 값이 같은지는 복호화한 뒤 비교해야
 *       한다.</li>
 *   <li>저장 위치({@code context})를 함께 인증한다. 다른 컬럼이나 다른 대화에서 옮겨 온 암호문은 복호화되지 않는다.</li>
 *   <li>첫 바이트에 형식 버전을 둔다. 나중에 키를 교체할 때 이전 키로 저장한 값을 구분하는 데 쓴다.</li>
 * </ul>
 */
public class SensitiveDataCipher {

	static final int KEY_BYTES = 32;

	private static final byte FORMAT_VERSION = 1;

	private static final String CIPHER = "AES/GCM/NoPadding";

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	private static final int HEADER_BYTES = 1 + IV_BYTES;

	private final SecureRandom secureRandom = new SecureRandom();

	private final SecretKeySpec key;

	/**
	 * @param key AES-256 키(32바이트)
	 * @throws IllegalArgumentException 키 길이가 맞지 않을 때
	 */
	public SensitiveDataCipher(byte[] key) {
		Assert.isTrue(key.length == KEY_BYTES,
				"DATA_ENCRYPTION_KEY must be " + KEY_BYTES + " bytes (see .env.example)");
		this.key = new SecretKeySpec(key, "AES");
	}

	/**
	 * @param plaintext 암호화할 값
	 * @param context 저장 위치(예: 테이블과 컬럼 이름). 복호화할 때 같은 값을 넘겨야 한다.
	 */
	public byte[] encrypt(byte[] plaintext, String context) {
		byte[] iv = new byte[IV_BYTES];
		this.secureRandom.nextBytes(iv);
		try {
			byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, iv, 0, context).doFinal(plaintext);
			return ByteBuffer.allocate(HEADER_BYTES + encrypted.length)
				.put(FORMAT_VERSION)
				.put(iv)
				.put(encrypted)
				.array();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to encrypt sensitive data: " + context, ex);
		}
	}

	/**
	 * @throws IllegalStateException 키나 저장 위치가 다르거나 값이 손상되었을 때. 값을 비운 것으로 처리하면 다음 저장에서
	 *         원래 값을 덮어쓰므로 오류로 끝낸다.
	 */
	public byte[] decrypt(byte[] data, String context) {
		if (data.length <= HEADER_BYTES || data[0] != FORMAT_VERSION) {
			throw new IllegalStateException("Unknown sensitive data format: " + context);
		}
		try {
			return cipher(Cipher.DECRYPT_MODE, data, 1, context).doFinal(data, HEADER_BYTES,
					data.length - HEADER_BYTES);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to decrypt sensitive data: " + context
					+ ". Check that DATA_ENCRYPTION_KEY has not changed.", ex);
		}
	}

	private Cipher cipher(int mode, byte[] iv, int ivOffset, String context) throws GeneralSecurityException {
		Cipher cipher = Cipher.getInstance(CIPHER);
		cipher.init(mode, this.key, new GCMParameterSpec(TAG_BITS, iv, ivOffset, IV_BYTES));
		cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
		return cipher;
	}

}
