package com.soragae.jipge.domain.member.entity;

import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.global.crypto.SensitiveDataCipher;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 금액(원)을 암호화해 {@code BYTEA} 컬럼에 저장한다(테이블 정의서 "JPA·SQLAlchemy 매핑 메모").
 *
 * <p>소득과 자산의 암호문을 서로 바꿔 넣을 수 없도록 컬럼마다 하위 클래스를 두고 컬럼 이름을 함께 인증한다. 암호화 키를
 * 쓰므로 스프링이 만드는 컨버터다.
 */
abstract class EncryptedAmountConverter implements AttributeConverter<Long, byte[]> {

	private final SensitiveDataCipher cipher;

	private final String context;

	EncryptedAmountConverter(SensitiveDataCipher cipher, String context) {
		this.cipher = cipher;
		this.context = context;
	}

	@Override
	public byte @Nullable [] convertToDatabaseColumn(@Nullable Long amount) {
		return (amount == null) ? null
				: this.cipher.encrypt(Long.toString(amount).getBytes(StandardCharsets.US_ASCII), this.context);
	}

	@Override
	public @Nullable Long convertToEntityAttribute(byte @Nullable [] data) {
		return (data == null) ? null
				: Long.valueOf(new String(this.cipher.decrypt(data, this.context), StandardCharsets.US_ASCII));
	}

	/** 월 소득({@code housing_profiles.income_enc}). */
	@Converter
	static class Income extends EncryptedAmountConverter {

		Income(SensitiveDataCipher cipher) {
			super(cipher, "housing_profiles.income_enc");
		}

	}

	/** 총자산({@code housing_profiles.assets_enc}). */
	@Converter
	static class Assets extends EncryptedAmountConverter {

		Assets(SensitiveDataCipher cipher) {
			super(cipher, "housing_profiles.assets_enc");
		}

	}

}
