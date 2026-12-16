package com.soragae.jipge.domain.member.entity;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.global.entity.BaseTimeEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 회원 계정({@code members}). 서비스 이용 권한과 가입 단계만 담는다.
 *
 * <p>닉네임·이메일 같은 개인정보는 {@link MemberProfile}에 따로 둔다. 인증·권한 확인은 이 엔티티만 읽으므로
 * 개인정보를 함께 불러오지 않는다. 같은 이유로 {@link MemberProfile}을 가리키는 필드를 두지 않는다. 양방향
 * {@code @OneToOne(mappedBy)}는 지연 로딩이 되지 않아 회원을 조회할 때마다 프로필 조회 쿼리가 추가로 나가기 때문이다.
 *
 * <p>탈퇴하면 행을 삭제하며, 프로필·로그인 수단·동의 기록은 DB의 {@code ON DELETE CASCADE}로 함께 삭제된다.
 */
@Entity
@Table(name = "members")
public class Member extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 10)
	private MemberRole role;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 10)
	private MemberStatus status;

	/** 첫 로그인 온보딩 화면을 마쳤는지 나타낸다. 주거 프로필 입력 여부와는 관계없다. */
	@Column(name = "onboarding_completed", nullable = false)
	private boolean onboardingCompleted;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Member() {
	}

	private Member(MemberRole role, MemberStatus status) {
		this.role = role;
		this.status = status;
		this.onboardingCompleted = false;
	}

	/**
	 * 첫 소셜 로그인으로 자동 가입하는 회원을 만든다. 일반 회원 권한의 {@link MemberStatus#PENDING} 상태로 시작하며,
	 * 필수 약관에 모두 동의하면 {@link #activate()}로 이용 가능 상태가 된다.
	 */
	public static Member createPending() {
		return new Member(MemberRole.USER, MemberStatus.PENDING);
	}

	/**
	 * 필수 약관 동의를 마친 회원을 이용 가능 상태로 바꾼다. 이미 이용 가능 상태이면 아무것도 바꾸지 않는다.
	 */
	public void activate() {
		this.status = MemberStatus.ACTIVE;
	}

	/** 첫 로그인 온보딩을 마친 것으로 기록한다. 이후 로그인에서는 온보딩 화면을 보여 주지 않는다. */
	public void completeOnboarding() {
		this.onboardingCompleted = true;
	}

	public boolean isActive() {
		return status == MemberStatus.ACTIVE;
	}

	/** 저장 전에는 DB가 번호를 매기지 않았으므로 {@code null}이다. */
	public @Nullable Long getId() {
		return id;
	}

	public MemberRole getRole() {
		return role;
	}

	public MemberStatus getStatus() {
		return status;
	}

	public boolean isOnboardingCompleted() {
		return onboardingCompleted;
	}

}
