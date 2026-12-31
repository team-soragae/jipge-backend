package com.soragae.jipge.domain.member.entity;

/**
 * 혼인 상태. 지원정책 판정 조건({@code conditions.person.maritalStatus}), {@code housing_profiles.marital_status}의 CHECK
 * 제약과 같은 값이다.
 */
public enum MaritalStatus {

	/** 미혼. 혼인한 적이 없다. */
	NEVER_MARRIED,

	/** 기혼. */
	MARRIED,

	/** 이혼·사별. */
	PREVIOUSLY_MARRIED

}
