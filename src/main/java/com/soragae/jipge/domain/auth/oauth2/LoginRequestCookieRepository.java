package com.soragae.jipge.domain.auth.oauth2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.WebUtils;

import com.soragae.jipge.domain.auth.token.AuthProperties;
import com.soragae.jipge.domain.auth.token.SessionSigningKey;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 소셜 로그인 진행 중의 인증 요청(state, nonce, PKCE code_verifier, 돌아갈 경로)을 서버 세션 대신 암호화한 쿠키에
 * 보관한다.
 *
 * <ul>
 *   <li>서버에 로그인 대기 상태를 두지 않는다. 로그인 시작 URL을 반복 호출해도 서버 메모리가 쌓이지 않고, 서버가 여러
 *       대여도 어느 서버로 콜백이 와도 처리된다.</li>
 *   <li>AES-256-GCM으로 암호화해 브라우저가 내용을 읽거나(code_verifier·nonce 유출) 바꿀 수 없다. 복호화에 성공한
 *       값만 역직렬화하고, 역직렬화할 수 있는 클래스도 제한한다.</li>
 *   <li>키는 세션 JWT 서명 키에서 파생한다({@link SessionSigningKey#deriveKey}). 별도 비밀 값이 필요 없다.</li>
 *   <li>쿠키는 로그인 경로({@value OAuth2LoginConfig#AUTHORIZATION_BASE_URI})에만 전송되고
 *       {@value #LOGIN_TIMEOUT_MINUTES}분 뒤 만료된다. 구글에서 돌아오는 최상위 이동에 실리도록
 *       {@code SameSite=Lax}로 둔다.</li>
 *   <li>state가 콜백의 state와 같을 때만 인증 요청을 돌려준다. 다른 사이트가 만든 콜백(로그인 CSRF)은 브라우저의
 *       쿠키와 state가 맞지 않아 실패한다.</li>
 * </ul>
 *
 * <p>콜백에서 인증 요청을 꺼낼 때 돌아갈 경로를 요청 속성에 옮겨 둔다. 성공·실패 처리기는
 * {@link ReturnToAuthorizationRequestResolver#consumeReturnTo}로 이 값을 읽는다.
 */
@Component
public class LoginRequestCookieRepository implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

	/** 로그인 대기 시간(분). 이 시간 안에 구글 로그인을 마치지 않으면 다시 시작해야 한다. */
	static final int LOGIN_TIMEOUT_MINUTES = 10;

	static final Duration LOGIN_TIMEOUT = Duration.ofMinutes(LOGIN_TIMEOUT_MINUTES);

	/** 키 파생 용도. 바꾸면 진행 중인 로그인만 실패하고 다른 영향은 없다. */
	private static final String KEY_PURPOSE = "jipge/oauth2-login-request-cookie/v1";

	private static final String COOKIE = "oauth2-login";

	private static final String CIPHER = "AES/GCM/NoPadding";

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	/** 역직렬화를 허용하는 클래스. 인증 요청이 쓰는 JDK 컬렉션과 Spring Security 타입, 이 클래스의 저장 형식뿐이다. */
	private static final ObjectInputFilter DESERIALIZATION_FILTER = ObjectInputFilter.Config.createFilter(
			"maxdepth=10;maxrefs=1000;maxbytes=65536;java.base/*;org.springframework.security.**;"
					+ "com.soragae.jipge.domain.auth.oauth2.LoginRequestCookieRepository$StoredLoginRequest;!*");

	private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

	private static final Base64.Decoder BASE64_URL_DECODER = Base64.getUrlDecoder();

	private final SecureRandom secureRandom = new SecureRandom();

	private final SecretKeySpec key;

	private final Clock clock;

	private final boolean secure;

	private final String cookieName;

	public LoginRequestCookieRepository(SessionSigningKey signingKey, AuthProperties properties, Clock clock) {
		this.key = new SecretKeySpec(signingKey.deriveKey(KEY_PURPOSE), "AES");
		this.clock = clock;
		this.secure = properties.cookie().secure();
		this.cookieName = this.secure ? "__Secure-" + COOKIE : COOKIE;
	}

	public String cookieName() {
		return this.cookieName;
	}

	@Override
	public @Nullable OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
		String state = request.getParameter(OAuth2ParameterNames.STATE);
		if (state == null) {
			return null;
		}
		OAuth2AuthorizationRequest authorizationRequest = read(request);
		return (authorizationRequest != null && state.equals(authorizationRequest.getState())) ? authorizationRequest
				: null;
	}

	@Override
	public void saveAuthorizationRequest(@Nullable OAuth2AuthorizationRequest authorizationRequest,
			HttpServletRequest request, HttpServletResponse response) {
		if (authorizationRequest == null) {
			writeCookie(response, "", Duration.ZERO);
			return;
		}
		Instant expiresAt = Instant.now(this.clock).plus(LOGIN_TIMEOUT);
		writeCookie(response, encrypt(new StoredLoginRequest(authorizationRequest, expiresAt.toEpochMilli())),
				LOGIN_TIMEOUT);
	}

	@Override
	public @Nullable OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
			HttpServletResponse response) {
		OAuth2AuthorizationRequest authorizationRequest = loadAuthorizationRequest(request);
		if (authorizationRequest == null) {
			return null;
		}
		writeCookie(response, "", Duration.ZERO);
		Object returnTo = authorizationRequest
			.getAttribute(ReturnToAuthorizationRequestResolver.RETURN_TO_ATTRIBUTE);
		if (returnTo != null) {
			request.setAttribute(ReturnToAuthorizationRequestResolver.RETURN_TO_ATTRIBUTE, returnTo);
		}
		return authorizationRequest;
	}

	/** 쿠키를 복호화해 인증 요청을 꺼낸다. 쿠키가 없거나, 변조·손상되었거나, 만료되었으면 {@code null}이다. */
	private @Nullable OAuth2AuthorizationRequest read(HttpServletRequest request) {
		Cookie cookie = WebUtils.getCookie(request, this.cookieName);
		if (cookie == null || !StringUtils.hasText(cookie.getValue())) {
			return null;
		}
		StoredLoginRequest stored = decrypt(cookie.getValue());
		if (stored == null || Instant.now(this.clock).toEpochMilli() > stored.expiresAt()) {
			return null;
		}
		return stored.authorizationRequest();
	}

	private String encrypt(StoredLoginRequest stored) {
		try {
			byte[] iv = new byte[IV_BYTES];
			this.secureRandom.nextBytes(iv);
			Cipher cipher = Cipher.getInstance(CIPHER);
			cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, iv));
			cipher.updateAAD(this.cookieName.getBytes(StandardCharsets.US_ASCII));
			byte[] encrypted = cipher.doFinal(serialize(stored));
			return BASE64_URL.encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
				.put(iv)
				.put(encrypted)
				.array());
		}
		catch (GeneralSecurityException | IOException ex) {
			throw new IllegalStateException("Failed to encrypt the login request", ex);
		}
	}

	/** 복호화와 역직렬화. 인증 태그가 맞지 않으면(변조, 다른 키) 역직렬화 전에 거부한다. */
	private @Nullable StoredLoginRequest decrypt(String value) {
		try {
			byte[] data = BASE64_URL_DECODER.decode(value);
			if (data.length <= IV_BYTES) {
				return null;
			}
			Cipher cipher = Cipher.getInstance(CIPHER);
			cipher.init(Cipher.DECRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
			cipher.updateAAD(this.cookieName.getBytes(StandardCharsets.US_ASCII));
			return deserialize(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES));
		}
		catch (IllegalArgumentException | GeneralSecurityException | IOException | ClassNotFoundException
				| ClassCastException ex) {
			return null;
		}
	}

	private static byte[] serialize(StoredLoginRequest stored) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(new DeflaterOutputStream(bytes))) {
			out.writeObject(stored);
		}
		return bytes.toByteArray();
	}

	private static StoredLoginRequest deserialize(byte[] data) throws IOException, ClassNotFoundException {
		try (ObjectInputStream in = new ObjectInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))) {
			in.setObjectInputFilter(DESERIALIZATION_FILTER);
			return (StoredLoginRequest) in.readObject();
		}
	}

	private void writeCookie(HttpServletResponse response, String value, Duration maxAge) {
		ResponseCookie cookie = ResponseCookie.from(this.cookieName, value)
			.httpOnly(true)
			.secure(this.secure)
			.sameSite("Lax")
			.path(OAuth2LoginConfig.AUTHORIZATION_BASE_URI)
			.maxAge(maxAge)
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}

	/**
	 * 쿠키에 담는 값.
	 *
	 * @param authorizationRequest 인증 요청
	 * @param expiresAt 만료 시각(epoch ms). 쿠키 {@code Max-Age}와 별개로 서버에서도 확인한다(브라우저가 지키지 않거나
	 *        쿠키를 복사해 다시 보내는 경우).
	 */
	record StoredLoginRequest(OAuth2AuthorizationRequest authorizationRequest, long expiresAt) implements Serializable {

		@Serial
		private static final long serialVersionUID = 1L;

	}

}
