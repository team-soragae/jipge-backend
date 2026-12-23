package com.soragae.jipge.domain.auth.internal;

/** 내부 API를 호출하는 서비스. 서비스마다 다른 토큰을 쓴다(API 명세 "Spring 내부 API"의 인증 열). */
public enum ServiceCaller {

	/** FastAPI API 서버. 턴 접수, 프로필 조회. */
	AI_API,
	/** FastAPI 작업자. 턴 완료·실패 보고, 실행 완료 보고, 보고서 조회. */
	AI_WORKER

}
