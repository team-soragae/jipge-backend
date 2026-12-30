package com.soragae.jipge.global.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

/** IP 해시가 같은 IP를 같은 값으로 만들고, 키를 모르면 계산할 수 없는 값인지 검증한다. 주소는 문서용 예시다. */
class IpHasherTest {

	private static final String IP = "203.0.113.77";

	private final IpHasher hasher = new IpHasher(new byte[32]);

	@Test
	void 같은_IP는_같은_64자_값이_되고_다른_IP나_다른_키면_달라진다() {
		byte[] otherKey = new byte[32];
		otherKey[0] = 1;

		assertThat(this.hasher.hash(IP)).matches("[0-9a-f]{64}")
			.isEqualTo(new IpHasher(new byte[32]).hash(" " + IP + " "))
			.isNotEqualTo(this.hasher.hash("203.0.113.78"))
			.isNotEqualTo(new IpHasher(otherKey).hash(IP));
		assertThat(this.hasher.hash("2001:DB8::1")).isEqualTo(this.hasher.hash("2001:db8::1"));
	}

	@Test
	void 키_없는_해시와_다르다() throws Exception {
		byte[] plain = MessageDigest.getInstance("SHA-256").digest(IP.getBytes(StandardCharsets.UTF_8));

		assertThat(this.hasher.hash(IP)).isNotEqualTo(HexFormat.of().formatHex(plain));
	}

}
