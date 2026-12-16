package com.soragae.jipge.domain.member.entity;

import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/**
 * 회원 개인정보({@code member_profiles}). 회원당 정확히 1행이며 가입할 때 {@link Member}와 같은 트랜잭션에서 만든다.
 *
 * <p>개인정보를 한 테이블에 모아 접근 권한·마스킹·삭제 범위를 한곳에서 관리한다. 주 키는 회원 ID를 그대로 쓴다
 * ({@link MapsId}). 그래서 회원 ID만 알면 회원을 먼저 읽지 않고 바로 조회할 수 있다.
 *
 * <p>주거 조건을 담는 주거 프로필({@code housing_profiles})과는 다른 테이블이다. 코드에서는 이름이 겹치지 않도록
 * {@code MemberProfile}과 {@code HousingProfile}처럼 항상 접두어를 붙인다.
 *
 * <p>시각 컬럼을 두지 않는다. 생성 시각은 {@code members.created_at}과 항상 같고, 수정 시각을 쓰는 기능이 없다.
 */
@Entity
@Table(name = "member_profiles")
public class MemberProfile {

	/** 닉네임 최대 길이. {@code VARCHAR(30)}은 문자 수로 세므로 UTF-16 길이가 아니라 코드 포인트 수로 비교한다. */
	public static final int NICKNAME_MAX_LENGTH = 30;

	@Id
	@Column(name = "member_id")
	private @Nullable Long memberId;

	@MapsId
	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id")
	private Member member;

	@Column(name = "nickname", nullable = false, length = NICKNAME_MAX_LENGTH)
	private String nickname;

	/** 화면 표시용이다. 구글 계정 이메일은 바뀔 수 있으므로 회원 식별에는 쓰지 않는다. */
	@Column(name = "email", length = 320)
	private @Nullable String email;

	@Column(name = "profile_image_url", length = 500)
	private @Nullable String profileImageUrl;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected MemberProfile() {
	}

	/**
	 * 가입하는 회원의 개인정보를 만든다. 저장하면 회원 ID가 그대로 이 행의 주 키가 된다.
	 *
	 * @param member 프로필 주인. 같은 트랜잭션에서 먼저 저장되어 있어야 한다.
	 * @param nickname 표시 이름. 공백이 아니어야 하며 {@value #NICKNAME_MAX_LENGTH}자를 넘을 수 없다.
	 *     소셜 계정 이름을 자르거나 기본값을 정하는 일은 호출하는 쪽에서 한다.
	 * @param email 소셜 계정 이메일. 제공자가 주지 않으면 {@code null}이다.
	 * @param profileImageUrl 소셜 계정 프로필 이미지 주소. 없으면 {@code null}이다.
	 * @throws IllegalArgumentException 닉네임이 비어 있거나 너무 길 때
	 */
	public MemberProfile(Member member, String nickname, @Nullable String email, @Nullable String profileImageUrl) {
		this.member = member;
		this.nickname = validateNickname(nickname);
		this.email = email;
		this.profileImageUrl = profileImageUrl;
	}

	/**
	 * 닉네임을 바꾼다. 사용자 입력은 요청 DTO에서 먼저 검증하며, 여기서는 DB 제약을 넘는 값이 저장되지 않도록 다시 확인한다.
	 *
	 * @throws IllegalArgumentException 닉네임이 비어 있거나 너무 길 때
	 */
	public void changeNickname(String nickname) {
		this.nickname = validateNickname(nickname);
	}

	private static String validateNickname(String nickname) {
		if (nickname.isBlank()) {
			throw new IllegalArgumentException("닉네임은 비어 있을 수 없다.");
		}
		if (nickname.codePointCount(0, nickname.length()) > NICKNAME_MAX_LENGTH) {
			throw new IllegalArgumentException("닉네임은 " + NICKNAME_MAX_LENGTH + "자를 넘을 수 없다.");
		}
		return nickname;
	}

	/** 저장 전에는 회원 ID가 복사되지 않았으므로 {@code null}이다. */
	public @Nullable Long getMemberId() {
		return memberId;
	}

	/** 지연 로딩 프록시를 돌려준다. 회원 정보에 접근하면 그때 조회 쿼리가 나간다. */
	public Member getMember() {
		return member;
	}

	public String getNickname() {
		return nickname;
	}

	public @Nullable String getEmail() {
		return email;
	}

	public @Nullable String getProfileImageUrl() {
		return profileImageUrl;
	}

}
