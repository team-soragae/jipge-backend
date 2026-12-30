-- 로그인 기록(보안 감사, NFR-002). 보관 기간(90일)이 지난 행은 정리 작업이 지운다.
CREATE TABLE login_histories (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- 회원을 찾지 못한 실패·취소와 탈퇴한 회원의 기록은 NULL이다.
    member_id  BIGINT,
    provider   VARCHAR(20) NOT NULL,
    result     VARCHAR(10) NOT NULL,
    -- IP 원문은 저장하지 않는다. 비밀 키를 쓰는 HMAC-SHA256(16진수 64자)이다.
    ip_hash    VARCHAR(64) NOT NULL,
    -- 브라우저가 보낸 User-Agent의 앞 200자
    user_agent VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_login_histories_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE SET NULL,
    CONSTRAINT ck_login_histories_result CHECK (result IN ('SUCCESS', 'FAIL', 'CANCELED'))
);

-- 보관 기간이 지난 기록을 찾는다.
CREATE INDEX idx_login_histories_created_at ON login_histories (created_at);
