package com.soragae.jipge.domain.member.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.MemberProfile;

/**
 * 회원 개인정보 저장소. 주 키가 회원 ID이므로 {@code findById(memberId)}로 회원을 먼저 읽지 않고 바로 조회한다.
 */
public interface MemberProfileRepository extends JpaRepository<MemberProfile, Long> {

}
