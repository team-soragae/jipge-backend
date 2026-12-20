package com.soragae.jipge.domain.member.repository;

import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.member.entity.MemberConsent;

/**
 * 약관 동의 기록 저장소.
 */
public interface MemberConsentRepository extends JpaRepository<MemberConsent, Long> {

	/** 회원이 동의한 약관 버전의 ID. */
	@Query("select c.terms.id from MemberConsent c where c.member.id = :memberId")
	Set<Long> findTermsIdsByMemberId(@Param("memberId") long memberId);

}
