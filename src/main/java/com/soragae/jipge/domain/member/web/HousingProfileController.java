package com.soragae.jipge.domain.member.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.member.dto.HousingProfileResponse;
import com.soragae.jipge.domain.member.dto.HousingProfileUpdateRequest;
import com.soragae.jipge.domain.member.dto.HousingProfileVersionResponse;
import com.soragae.jipge.domain.member.service.HousingProfileService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 주거 프로필 API(API 명세 "주거 프로필"). 본인 프로필만 다룬다.
 */
@Tag(name = "주거 프로필")
@RestController
@RequestMapping("/api/v1/me/profile")
public class HousingProfileController {

	private final HousingProfileService housingProfileService;

	public HousingProfileController(HousingProfileService housingProfileService) {
		this.housingProfileService = housingProfileService;
	}

	@Operation(summary = "프로필 조회", description = "입력하지 않은 항목은 null이다. 저장한 적이 없으면 version이 0이다.")
	@ApiResponse(responseCode = "200", description = "내 주거 프로필")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@GetMapping
	public HousingProfileResponse get(@Parameter(hidden = true) CurrentMember member) {
		return this.housingProfileService.getProfile(member.requireActive().memberId());
	}

	@Operation(summary = "프로필 저장",
			description = "보낸 항목만 바꾸고 version을 1 올린다. null로 보낸 항목은 지운다. expectedVersion에는 조회할 때 받은 "
					+ "version을 보낸다.")
	@ApiResponse(responseCode = "200", description = "저장한 뒤의 버전")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403",
			description = "SENSITIVE_CONSENT_REQUIRED: 민감정보 동의 없이 소득·자산을 보냄. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "409", description = "PROFILE_VERSION_CONFLICT: 조회한 뒤에 프로필이 바뀜")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류")
	@PutMapping
	public HousingProfileVersionResponse update(@Parameter(hidden = true) CurrentMember member,
			@Valid @RequestBody HousingProfileUpdateRequest request) {
		return new HousingProfileVersionResponse(
				this.housingProfileService.update(member.requireActive().memberId(), request));
	}

	@Operation(summary = "소득·자산 삭제", description = "소득·자산만 지운다. 민감정보 동의는 그대로 둔다. 저장한 값이 없어도 204다.")
	@ApiResponse(responseCode = "204", description = "삭제 완료")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@DeleteMapping("/financial")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteFinancial(@Parameter(hidden = true) CurrentMember member) {
		this.housingProfileService.deleteFinancial(member.requireActive().memberId());
	}

}
