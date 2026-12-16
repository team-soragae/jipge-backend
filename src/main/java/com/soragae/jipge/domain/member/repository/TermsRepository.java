package com.soragae.jipge.domain.member.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.Terms;

/**
 * 약관 버전 저장소. 시행 중인 최신 버전 조회는 약관 동의 기능(#11)에서 요구사항과 함께 추가한다.
 */
public interface TermsRepository extends JpaRepository<Terms, Long> {

}
