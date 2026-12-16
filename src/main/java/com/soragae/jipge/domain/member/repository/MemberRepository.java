package com.soragae.jipge.domain.member.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.Member;

/**
 * 회원 계정 저장소. 회원을 삭제하면 프로필·로그인 수단·동의 기록은 DB의 {@code ON DELETE CASCADE}로 함께 삭제된다.
 */
public interface MemberRepository extends JpaRepository<Member, Long> {

}
