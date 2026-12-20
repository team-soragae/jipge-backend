package com.soragae.jipge.domain.member.dto;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.Terms;
import com.soragae.jipge.domain.member.entity.TermsType;

/**
 * 약관 한 건({@code GET /api/v1/terms}의 항목). 유형별로 지금 시행 중인 버전이다.
 *
 * @param id 약관 버전 ID. 동의할 때 {@code termsId}로 보낸다.
 * @param type 약관 유형
 * @param version 버전
 * @param required 필수 동의 여부
 * @param contentUrl 약관 본문 위치. 본문이 없는 유형(만 14세 이상 확인)은 {@code null}이다.
 */
public record TermsResponse(long id, TermsType type, String version, boolean required, @Nullable String contentUrl) {

	public static TermsResponse from(Terms terms) {
		return new TermsResponse(Objects.requireNonNull(terms.getId()), terms.getType(), terms.getVersion(),
				terms.isRequired(), terms.getContentUrl());
	}

}
