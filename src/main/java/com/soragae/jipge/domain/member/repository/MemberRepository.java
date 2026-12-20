package com.soragae.jipge.domain.member.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.member.entity.Member;

import jakarta.persistence.LockModeType;

/**
 * 회원 계정 저장소. 회원을 삭제하면 프로필·로그인 수단·동의 기록은 DB의 {@code ON DELETE CASCADE}로 함께 삭제된다.
 */
public interface MemberRepository extends JpaRepository<Member, Long> {

	/**
	 * 회원 행을 잠그고 읽는다. 같은 회원의 약관 동의가 동시에 들어와도 하나씩 처리해, 동의 기록이 중복 저장되거나 가입
	 * 단계가 어긋나지 않게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from Member m where m.id = :id")
	Optional<Member> findByIdForUpdate(@Param("id") long id);

}
