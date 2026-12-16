package com.soragae.jipge.domain.member.service;

import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberIdentity;
import com.soragae.jipge.domain.member.entity.MemberProfile;
import com.soragae.jipge.domain.member.repository.MemberIdentityRepository;
import com.soragae.jipge.domain.member.repository.MemberProfileRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;

/**
 * 소셜 계정으로 회원을 찾거나 새로 가입시킨다(REQ-001).
 *
 * <p>조회와 가입을 별도 트랜잭션으로 나눈다. 같은 새 계정의 로그인 요청이 동시에 들어오면 한쪽 가입이 고유 제약에 걸려
 * 실패하는데, PostgreSQL은 오류가 난 트랜잭션에서 더 조회할 수 없으므로 호출하는 쪽이 새 트랜잭션으로 다시 조회해야
 * 하기 때문이다.
 */
@Service
public class MemberRegistrationService {

	/** 소셜 계정에 이름이 없을 때 쓰는 닉네임. 이메일 앞부분처럼 개인정보가 드러나는 값은 쓰지 않는다. */
	public static final String DEFAULT_NICKNAME = "집게 회원";

	/** {@code member_profiles.email} 컬럼 길이. RFC 5321의 이메일 주소 최대 길이다. */
	static final int EMAIL_MAX_LENGTH = 320;

	/** {@code member_profiles.profile_image_url} 컬럼 길이. */
	static final int PROFILE_IMAGE_URL_MAX_LENGTH = 500;

	private final MemberRepository memberRepository;

	private final MemberProfileRepository memberProfileRepository;

	private final MemberIdentityRepository memberIdentityRepository;

	public MemberRegistrationService(MemberRepository memberRepository,
			MemberProfileRepository memberProfileRepository, MemberIdentityRepository memberIdentityRepository) {
		this.memberRepository = memberRepository;
		this.memberProfileRepository = memberProfileRepository;
		this.memberIdentityRepository = memberIdentityRepository;
	}

	/**
	 * 소셜 계정에 연결된 회원을 찾는다.
	 *
	 * @param provider 소셜 로그인 제공자
	 * @param providerUid 제공자가 발급한 계정 고유 ID
	 * @return 연결된 회원. 처음 로그인한 계정이면 비어 있다.
	 */
	@Transactional(readOnly = true)
	public Optional<LoginMember> findBySocialAccount(AuthProvider provider, String providerUid) {
		return memberIdentityRepository.findByProviderAndProviderUid(provider, providerUid)
			.map(MemberIdentity::getMember)
			.map((member) -> new LoginMember(requireId(member), member.getRole(), member.getStatus(), false));
	}

	/**
	 * 소셜 계정으로 회원을 새로 가입시킨다. 계정, 개인정보, 로그인 수단을 한 트랜잭션에서 저장하며, 회원은 필수 약관에
	 * 동의하기 전까지 {@link com.soragae.jipge.domain.member.entity.MemberStatus#PENDING} 상태다.
	 *
	 * <p>프로필 값은 다음과 같이 정리한다. 다시 로그인할 때는 프로필을 덮어쓰지 않으므로, 사용자가 바꾼 닉네임이 유지된다.
	 * <ul>
	 *   <li>닉네임: 계정 이름의 앞뒤 공백을 지우고 {@value MemberProfile#NICKNAME_MAX_LENGTH}자로 자른다. 이름이 없으면
	 *       {@value #DEFAULT_NICKNAME}을 쓴다.</li>
	 *   <li>이메일·프로필 이미지 주소: 컬럼 길이를 넘으면 잘린 값이 잘못된 주소가 되므로 자르지 않고 저장하지 않는다.</li>
	 * </ul>
	 *
	 * @param account 제공자가 확인한 계정 정보
	 * @return 가입한 회원
	 * @throws org.springframework.dao.DataIntegrityViolationException 같은 소셜 계정이 이미 다른 요청에서 가입되었을 때.
	 *     이 트랜잭션은 롤백되며, 호출하는 쪽은 {@link #findBySocialAccount}로 다시 조회한다.
	 */
	@Transactional
	public LoginMember register(SocialAccount account) {
		Member member = memberRepository.save(Member.createPending());
		memberProfileRepository.save(new MemberProfile(member, toNickname(account.name()),
				limitLength(account.email(), EMAIL_MAX_LENGTH),
				limitLength(account.profileImageUrl(), PROFILE_IMAGE_URL_MAX_LENGTH)));
		// 고유 제약 위반을 커밋 시점이 아니라 여기서 드러내 호출하는 쪽이 같은 예외 타입으로 처리하게 한다.
		memberIdentityRepository
			.saveAndFlush(new MemberIdentity(member, account.provider(), account.providerUid()));
		return new LoginMember(requireId(member), member.getRole(), member.getStatus(), true);
	}

	static String toNickname(@Nullable String name) {
		if (name == null || name.isBlank()) {
			return DEFAULT_NICKNAME;
		}
		String stripped = name.strip();
		if (stripped.codePointCount(0, stripped.length()) <= MemberProfile.NICKNAME_MAX_LENGTH) {
			return stripped;
		}
		int end = stripped.offsetByCodePoints(0, MemberProfile.NICKNAME_MAX_LENGTH);
		return stripped.substring(0, end).strip();
	}

	private static @Nullable String limitLength(@Nullable String value, int maxLength) {
		if (value == null || value.isBlank() || value.length() > maxLength) {
			return null;
		}
		return value;
	}

	private static long requireId(Member member) {
		return Objects.requireNonNull(member.getId(), "member must be persisted");
	}

}
