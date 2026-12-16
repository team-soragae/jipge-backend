package com.soragae.jipge.domain.member.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.MemberIdentity;

/**
 * 소셜 로그인 수단 저장소.
 */
public interface MemberIdentityRepository extends JpaRepository<MemberIdentity, Long> {

	/**
	 * 소셜 로그인 콜백에서 제공자 계정에 연결된 로그인 수단을 찾는다. {@code (provider, provider_uid)} 고유 제약의
	 * 인덱스를 사용한다.
	 *
	 * @param provider 소셜 로그인 제공자
	 * @param providerUid 제공자가 발급한 계정 고유 ID(구글은 {@code sub})
	 * @return 연결된 로그인 수단. 처음 로그인한 계정이면 비어 있으며, 이때 호출하는 쪽에서 자동 가입시킨다.
	 */
	Optional<MemberIdentity> findByProviderAndProviderUid(AuthProvider provider, String providerUid);

}
