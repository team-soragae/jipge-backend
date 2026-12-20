package com.soragae.jipge.domain.member.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * 약관 동의 요청({@code POST /api/v1/me/consents}).
 *
 * @param agreements 약관별 동의 여부. 약관 목록에서 받은 ID만 보낼 수 있다.
 */
public record ConsentRequest(@NotEmpty @Valid List<Agreement> agreements) {

	/**
	 * @param termsId 약관 버전 ID
	 * @param agreed 동의 여부
	 */
	public record Agreement(@NotNull Long termsId, @NotNull Boolean agreed) {

	}

}
