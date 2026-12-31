package com.soragae.jipge.domain.member.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.member.entity.MemberConsent;
import com.soragae.jipge.domain.member.entity.Terms;
import com.soragae.jipge.domain.member.entity.TermsType;

/**
 * 약관 동의 기록 저장소.
 */
public interface MemberConsentRepository extends JpaRepository<MemberConsent, Long> {

	/** 회원이 동의한 약관 버전의 ID. 철회한 동의는 뺀다. */
	@Query("select c.terms.id from MemberConsent c where c.member.id = :memberId and c.revokedAt is null")
	Set<Long> findTermsIdsByMemberId(@Param("memberId") long memberId);

	/** 회원이 동의한 약관 버전. 철회한 동의는 뺀다. */
	@Query("select t from MemberConsent c join c.terms t where c.member.id = :memberId and c.revokedAt is null")
	List<Terms> findTermsByMemberId(@Param("memberId") long memberId);

	/** 회원의 약관 버전 동의 기록. 철회한 기록도 찾는다. */
	Optional<MemberConsent> findByMemberIdAndTermsId(long memberId, long termsId);

	/** 철회하지 않은 동의 기록. 약관이 개정되었으면 여러 버전이 나올 수 있다. */
	@Query("""
			select c from MemberConsent c
			where c.member.id = :memberId and c.terms.type = :type and c.revokedAt is null""")
	List<MemberConsent> findActive(@Param("memberId") long memberId, @Param("type") TermsType type);

	/** 이 유형의 약관에 동의한 상태인지. 약관의 어느 버전에 동의했든 유효한 것으로 본다. */
	@Query("""
			select count(c) > 0 from MemberConsent c
			where c.member.id = :memberId and c.terms.type = :type and c.revokedAt is null""")
	boolean existsActive(@Param("memberId") long memberId, @Param("type") TermsType type);

}
