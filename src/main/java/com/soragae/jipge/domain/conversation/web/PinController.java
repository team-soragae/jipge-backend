package com.soragae.jipge.domain.conversation.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.PinCreateRequest;
import com.soragae.jipge.domain.conversation.dto.PinCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.PinResponse;
import com.soragae.jipge.domain.conversation.service.PinService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 카드 핀 API(API 명세 "대화·결과·핀"). 회원만 쓸 수 있다(NFR-002).
 */
@Tag(name = "대화")
@RestController
@RequestMapping("/api/v1/me/pins")
public class PinController {

	private final PinService pinService;

	public PinController(PinService pinService) {
		this.pinService = pinService;
	}

	@Operation(summary = "핀 목록", description = "내가 고정한 카드를 조회한다. 대화창 오른쪽 영역과 마이페이지에서 쓰며, "
			+ "conversationId로 원래 대화로 이동한다.")
	@ApiResponse(responseCode = "200", description = "핀 목록")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@GetMapping
	public List<PinResponse> list(@Parameter(hidden = true) CurrentMember member) {
		return this.pinService.list(member.requireActive().memberId());
	}

	@Operation(summary = "카드 핀", description = "카드를 핀으로 고정한다. 본인 대화의 카드만 고정할 수 있다.")
	@ApiResponse(responseCode = "201", description = "핀 고정")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 카드. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 카드")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PinCreatedResponse pin(@Parameter(hidden = true) CurrentMember member,
			@Valid @RequestBody PinCreateRequest request) {
		return this.pinService.pin(member.requireActive().memberId(), request.componentId());
	}

	@Operation(summary = "핀 해제", description = "핀을 해제한다.")
	@ApiResponse(responseCode = "204", description = "핀 해제")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 핀. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 핀")
	@DeleteMapping("/{pinId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void unpin(@Parameter(hidden = true) CurrentMember member, @PathVariable long pinId) {
		this.pinService.unpin(member.requireActive().memberId(), pinId);
	}

}
