-- 대화·결과 테이블: 대화, 턴, 메시지, Tool 실행 결과, 카드, 핀, 위험분석 이력 7개 테이블을 만든다(#5).
-- 컬럼과 제약은 테이블 정의서 v2.1의 7~13절을 따른다.
-- 테이블은 접속 계정의 기본 스키마(jipge_back)에 만들어지므로 스키마 이름을 붙이지 않는다.
-- ULID 문자열 ID(c_, t_, msg_, res_, cmp_)는 서버가 만들어 넣는다. 비회원 데이터는 테이블 없이 Valkey에 둔다.
-- 주거 프로필(housing_profiles)과 로그인 기록(login_histories)은 해당 기능을 개발할 때 별도 버전으로 추가한다.

-- 대화: 회원 대화와 대화 상태(채팅과 카드가 함께 쓰는 조건)를 담는다(REQ-012, REQ-023, D-35).
CREATE TABLE conversations (
    -- 'c_' + ULID
    id                   VARCHAR(30)  PRIMARY KEY,
    member_id            BIGINT       NOT NULL,
    -- 첫 질문을 바탕으로 자동 생성한다(REQ-060).
    title                VARCHAR(100),
    status               VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',
    -- 형식은 상태 설계서 v1.0을 따른다. 32KB 상한과 소득·자산 암호화는 애플리케이션에서 처리한다.
    state                JSONB        NOT NULL DEFAULT '{}',
    -- 턴 완료 때 base_state_version이 같을 때만 1 올린다(낙관적 잠금).
    state_version        INT          NOT NULL DEFAULT 0,
    state_schema_version INT          NOT NULL DEFAULT 1,
    last_message_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- 삭제 시각이다. 7일 뒤 배치가 행을 삭제한다.
    deleted_at           TIMESTAMPTZ,
    CONSTRAINT fk_conversations_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT ck_conversations_status CHECK (status IN ('ACTIVE', 'DELETED'))
);

-- 대화 목록을 최신순으로 조회할 때 쓴다(REQ-060).
CREATE INDEX idx_conversations_member_last_message ON conversations (member_id, last_message_at DESC)
    WHERE status = 'ACTIVE';

-- 위 인덱스는 ACTIVE 행만 담으므로, 회원 삭제 시 CASCADE에 쓸 FK 인덱스를 따로 둔다.
CREATE INDEX idx_conversations_member_id ON conversations (member_id);

-- 턴: 질문 한 번의 실행 기록이며 요청 ID 역할을 한다(NFR-017).
CREATE TABLE turns (
    -- 't_' + ULID. Spring이 턴 접수 때 만든다.
    id                   VARCHAR(30) PRIMARY KEY,
    conversation_id      VARCHAR(30) NOT NULL,
    client_message_id    VARCHAR(64) NOT NULL,
    input_type           VARCHAR(12) NOT NULL,
    -- 서버가 재시작하면 RUNNING으로 남은 턴은 INTERRUPTED로 바꾼다.
    status               VARCHAR(12) NOT NULL DEFAULT 'RUNNING',
    base_state_version   INT         NOT NULL,
    result_state_version INT,
    -- Tool 호출 기록이다. 민감정보는 넣지 않는다.
    trace                JSONB       NOT NULL DEFAULT '[]',
    -- 첫 이벤트까지 걸린 시간이다(NFR-006).
    first_event_ms       INT,
    total_ms             INT,
    error_code           VARCHAR(40),
    started_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at         TIMESTAMPTZ,
    CONSTRAINT fk_turns_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT ck_turns_input_type CHECK (input_type IN ('MESSAGE', 'ONBOARDING', 'ACTION')),
    CONSTRAINT ck_turns_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'INTERRUPTED')),
    -- 같은 요청이 두 번 실행되지 않게 막는다. 인덱스가 conversation_id로 시작하므로 FK 인덱스를 겸한다.
    CONSTRAINT uk_turns_conversation_client_message UNIQUE (conversation_id, client_message_id)
);

-- 같은 대화에서 실행 중인 턴이 있는지 확인할 때 쓴다.
CREATE INDEX idx_turns_conversation_running ON turns (conversation_id)
    WHERE status = 'RUNNING';

-- 메시지: 사용자와 AI가 주고받은 메시지다(REQ-012).
CREATE TABLE messages (
    -- 'msg_' + ULID
    id              VARCHAR(30) PRIMARY KEY,
    conversation_id VARCHAR(30) NOT NULL,
    turn_id         VARCHAR(30) NOT NULL,
    -- 대화 안에서의 순서다.
    seq             INT         NOT NULL,
    role            VARCHAR(10) NOT NULL,
    content         TEXT        NOT NULL,
    -- 온보딩·카드 제출값이다.
    input_payload   JSONB,
    -- PARTIAL은 중단된 답변이다.
    status          VARCHAR(10) NOT NULL DEFAULT 'COMPLETE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_messages_turn FOREIGN KEY (turn_id) REFERENCES turns (id) ON DELETE CASCADE,
    CONSTRAINT ck_messages_role CHECK (role IN ('USER', 'ASSISTANT')),
    CONSTRAINT ck_messages_status CHECK (status IN ('COMPLETE', 'PARTIAL')),
    -- 대화를 다시 열 때 순서대로 읽는다. 인덱스가 conversation_id로 시작하므로 FK 인덱스를 겸한다.
    CONSTRAINT uk_messages_conversation_seq UNIQUE (conversation_id, seq)
);

CREATE INDEX idx_messages_turn_id ON messages (turn_id);

-- Tool 실행 결과: 회원의 채팅과 탭 실행 결과를 저장하며, 저장한 뒤에는 고치지 않는다(NFR-014).
CREATE TABLE analysis_results (
    -- 'res_' + ULID. FastAPI가 만든다.
    id              VARCHAR(30) PRIMARY KEY,
    member_id       BIGINT      NOT NULL,
    -- 탭에서 실행한 결과는 대화와 턴이 없다.
    conversation_id VARCHAR(30),
    turn_id         VARCHAR(30),
    source          VARCHAR(5)  NOT NULL,
    -- recommend_regions, judge_eligibility, search_notices, compare_housing_cost, analyze_risk
    tool            VARCHAR(50) NOT NULL,
    schema_version  INT         NOT NULL DEFAULT 1,
    -- 계산 입력 전체다(What-if 가정값 포함). 소득·자산은 구간값만 담는다.
    input           JSONB       NOT NULL,
    -- 계산 출력 전체다. 위험분석 보고서는 이름을 마스킹해 담는다.
    output          JSONB       NOT NULL,
    -- 계산에 쓴 대화 조건 버전(D-35)과 프로필 버전이다.
    state_version   INT,
    profile_version INT,
    -- 가정 조건으로 계산한 결과다(REQ-037).
    is_what_if      BOOLEAN     NOT NULL DEFAULT FALSE,
    rule_version    VARCHAR(30) NOT NULL,
    data_version    VARCHAR(30) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_analysis_results_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT fk_analysis_results_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_analysis_results_turn FOREIGN KEY (turn_id) REFERENCES turns (id) ON DELETE CASCADE,
    CONSTRAINT ck_analysis_results_source CHECK (source IN ('CHAT', 'TAB'))
);

-- 회원의 Tool별 결과를 최신순으로 조회할 때 쓴다. member_id로 시작하므로 FK 인덱스를 겸한다.
CREATE INDEX idx_analysis_results_member_tool_created ON analysis_results (member_id, tool, created_at DESC);
CREATE INDEX idx_analysis_results_conversation_id ON analysis_results (conversation_id);
CREATE INDEX idx_analysis_results_turn_id ON analysis_results (turn_id);

-- 카드: 대화에 표시하는 카드다. 결과 카드는 analysis_results를 그대로 보여 준다(D-34).
CREATE TABLE ui_components (
    -- 'cmp_' + ULID. FastAPI가 만든다.
    id              VARCHAR(30)  PRIMARY KEY,
    conversation_id VARCHAR(30)  NOT NULL,
    -- 카드가 딸린 AI 메시지다.
    message_id      VARCHAR(30)  NOT NULL,
    -- 입력 카드는 결과가 없으므로 NULL이다.
    result_id       VARCHAR(30),
    -- 카드 유형 목록은 Agent 인터페이스 명세에서 관리하므로 CHECK를 걸지 않는다.
    type            VARCHAR(50)  NOT NULL,
    schema_version  INT          NOT NULL DEFAULT 1,
    -- 카드 데이터다. 64KB 상한은 애플리케이션에서 확인한다.
    props           JSONB        NOT NULL,
    -- LLM 맥락·접근성용 요약이다.
    fallback_text   VARCHAR(500) NOT NULL,
    -- SUPERSEDED면 화면에 "이전 조건 기준"으로 표시한다.
    status          VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE',
    superseded_by   VARCHAR(30),
    -- 대화 안에서의 순서다.
    seq             INT          NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_ui_components_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id) ON DELETE CASCADE,
    CONSTRAINT fk_ui_components_message FOREIGN KEY (message_id) REFERENCES messages (id),
    CONSTRAINT fk_ui_components_result FOREIGN KEY (result_id) REFERENCES analysis_results (id),
    CONSTRAINT fk_ui_components_superseded_by FOREIGN KEY (superseded_by) REFERENCES ui_components (id) ON DELETE SET NULL,
    CONSTRAINT ck_ui_components_status CHECK (status IN ('ACTIVE', 'SUPERSEDED'))
);

-- 대화를 다시 열 때 순서대로 읽는다. conversation_id로 시작하므로 FK 인덱스를 겸한다.
CREATE INDEX idx_ui_components_conversation_seq ON ui_components (conversation_id, seq);
CREATE INDEX idx_ui_components_message_id ON ui_components (message_id);
CREATE INDEX idx_ui_components_result_id ON ui_components (result_id);
CREATE INDEX idx_ui_components_superseded_by ON ui_components (superseded_by);

-- 핀: 회원이 고정한 카드다(REQ-009, REQ-017).
CREATE TABLE pins (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id    BIGINT      NOT NULL,
    component_id VARCHAR(30) NOT NULL,
    pinned_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_pins_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    -- 대화를 삭제하면 카드와 함께 핀도 삭제된다(D-15).
    CONSTRAINT fk_pins_component FOREIGN KEY (component_id) REFERENCES ui_components (id) ON DELETE CASCADE,
    -- 인덱스가 member_id로 시작하므로 member_id FK 인덱스를 겸한다.
    CONSTRAINT uk_pins_member_component UNIQUE (member_id, component_id)
);

-- 핀 목록을 최신순으로 조회할 때 쓴다.
CREATE INDEX idx_pins_member_pinned ON pins (member_id, pinned_at DESC);
CREATE INDEX idx_pins_component_id ON pins (component_id);

-- 위험분석 이력: 분석이 끝난 경우에만 만든다. 원본 서류와 확인 전 추출값은 저장하지 않는다(D-19, D-23).
CREATE TABLE risk_analyses (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id      BIGINT       NOT NULL,
    -- 보고서 데이터가 담긴 결과다.
    result_id      VARCHAR(30)  NOT NULL,
    -- 목록 표시용 주소다. 호수 일부를 가린다.
    address_masked VARCHAR(200) NOT NULL,
    -- 보증금(원)
    deposit        BIGINT       NOT NULL,
    -- 등기부 발급일
    issued_date    DATE         NOT NULL,
    -- "안전"이라는 표현은 쓰지 않는다(D-22).
    overall_level  VARCHAR(15)  NOT NULL,
    -- 위험 신호 있음, 확인 필요, 확인 불가 항목 수다.
    signal_count   INT          NOT NULL DEFAULT 0,
    check_count    INT          NOT NULL DEFAULT 0,
    unknown_count  INT          NOT NULL DEFAULT 0,
    -- 사용자가 확인한 추출값이다. 개인 이름은 마스킹하고 주민번호는 저장하지 않는다.
    confirmed_data JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_risk_analyses_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT fk_risk_analyses_result FOREIGN KEY (result_id) REFERENCES analysis_results (id) ON DELETE CASCADE,
    CONSTRAINT ck_risk_analyses_deposit CHECK (deposit >= 0),
    CONSTRAINT ck_risk_analyses_overall_level CHECK (overall_level IN ('NO_SIGNAL', 'CHECK_NEEDED', 'SIGNAL')),
    -- 결과 하나에 이력은 하나다. FK 인덱스를 겸한다.
    CONSTRAINT uk_risk_analyses_result UNIQUE (result_id)
);

-- 위험분석 이력을 최신순으로 조회할 때 쓴다. member_id로 시작하므로 FK 인덱스를 겸한다.
CREATE INDEX idx_risk_analyses_member_created ON risk_analyses (member_id, created_at DESC);
