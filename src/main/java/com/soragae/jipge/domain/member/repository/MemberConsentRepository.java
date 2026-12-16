package com.soragae.jipge.domain.member.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.MemberConsent;

/**
 * 약관 동의 기록 저장소. 필수 약관 동의 여부 확인은 약관 동의 기능(#11)에서 요구사항과 함께 추가한다.
 */
public interface MemberConsentRepository extends JpaRepository<MemberConsent, Long> {

}
