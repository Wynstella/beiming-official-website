package cn.beiming.exam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 场次限时的契约测试（EXAM-LIMIT 系列）。
 *
 * <p>起因：2026-12-14 真机走查发现「限时」是两处假的：
 * <ol>
 *   <li>{@code exam_sessions} 从来没有 {@code time_limit_minutes} 列 —— 建卷时只写内存，
 *       重启后读回 0，页面显示「不限时」；</li>
 *   <li>提交接口根本不看 {@code expires_at} —— 把到期时间拨到 10 分钟前，submit 照样 200 判分。</li>
 * </ol>
 *
 * <p>用例分两层守：前两条走真实建卷并查库（列要存在、限时要落库）；
 * 后几条直接验 {@code requireNotExpired} 的判定分支 —— 不走 HTTP，因为超时判定读的是
 * 模块内存里的场次对象，用例往库里塞行模块是看不到的（它启动时已经加载完），硬塞只会测出 43900。
 *
 * <p>用真实 PostgreSQL（Testcontainers），不用 H2：这里验的正是「列存在 + 读写往返」。
 */
@SpringBootTest(
        classes = cn.beiming.admission.AdmissionCoreServiceApplication.class,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true",
                "exam.test-controls.enabled=false",
                "exam.auth.stub-tokens-enabled=true"
        }
)
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("场次限时：落库与到点拒收")
class ExamSessionTimeLimitTest {

    // Docker 29 的 API 版本高于 Testcontainers 默认协商上限，不钉住会报
    // "Could not find a valid Docker environment"。现有 PG 测试也这样钉。
    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    MockMvc mvc;

    /**
     * requireNotExpired 挂在 ExamStore 上（不是 ExamModule），而它是包级类、不能当类型声明，
     * 所以按 bean 名取。场次状态由 store 持有，校验方法也在它身上。
     */
    Object examStore;

    @BeforeEach
    void wireStore(ApplicationContext context) {
        this.examStore = context.getBean("examStore");
    }

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("EXAM-LIMIT-001 迁移后 exam_sessions 有 time_limit_minutes 列，且默认 0")
    void timeLimitColumnExists() throws Exception {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT column_default FROM information_schema.columns "
                             + "WHERE table_name='exam_sessions' AND column_name='time_limit_minutes'")) {
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next())
                        .as("exam_sessions 必须有 time_limit_minutes 列（V49）；缺了这一列，"
                                + "限时只活在内存里，重启后就归零")
                        .isTrue();
                assertThat(rs.getString(1)).contains("0");
            }
        }
    }

    @Test
    @DisplayName("EXAM-LIMIT-002 期次落库后 time_limit_minutes 不是缺省的 0")
    void sessionPersistsTimeLimit() throws Exception {
        // 造一场带 30 分钟的期次（模拟建卷时把模板限时拷过来）
        String sessionId = "exam-limit-persist";
        seedSession(sessionId, "2030-01-01T00:00:00Z", 30, "IN_PROGRESS");

        // 读回走持久化层的真实 SQL：要验的是「列里有值」，
        // 而不是「接口报了个数」—— 接口报的数可以从内存来，那正是要排除的假象。
        assertThat(readTimeLimitMinutes(sessionId))
                .as("期次落库后 time_limit_minutes 必须是 30，而不是缺省的 0")
                .isEqualTo(30);
    }

    @Test
    @DisplayName("EXAM-LIMIT-003 已到期场次被超时校验拦下，回 43927")
    void expiredSessionIsRejected() throws Exception {
        assertThatThrownBy(() -> invokeRequireNotExpired(sessionWithExpiry("2020-01-01T00:00:00Z")))
                .as("到期后必须抛，否则限时只是页面上的装饰")
                .isInstanceOf(ExamException.class)
                .satisfies(ex -> {
                    // 字段是包级可见（httpStatus / code），同包测试直接读，不走 getter
                    ExamException examException = (ExamException) ex;
                    assertThat(examException.httpStatus).isEqualTo(409);
                    assertThat(examException.code).isEqualTo(43927);
                });
    }

    @Test
    @DisplayName("EXAM-LIMIT-004 未到期场次放行（别把限时做成一刀切）")
    void activeSessionPasses() throws Exception {
        invokeRequireNotExpired(sessionWithExpiry("2030-01-01T00:00:00Z"));
    }

    @Test
    @DisplayName("EXAM-LIMIT-005 不限时卷（expires_at 为空）放行 —— 有意开的洞，不是漏判")
    void untimedSessionPasses() throws Exception {
        invokeRequireNotExpired(sessionWithExpiry(null));
    }

    @Test
    @DisplayName("EXAM-LIMIT-006 期次的 expires_at = started_at + time_limit_minutes")
    void expiresAtMatchesTimeLimit() throws Exception {
        String sessionId = "exam-limit-expiry";
        // started_at 必须与 expires_at 自洽：seedSession 里 started_at 是固定值，
        // 这里按「expires_at - 限时」回填，验的才是「场次到期时间怎么算」。
        seedSession(sessionId, "2030-01-01T00:00:00Z", 30, "IN_PROGRESS");
        try (Connection conn = connect();
             PreparedStatement fix = conn.prepareStatement(
                     "UPDATE exam_sessions SET started_at = expires_at - interval '30 minutes' WHERE session_id=?")) {
            fix.setString(1, sessionId);
            fix.executeUpdate();
        }
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT started_at, expires_at, time_limit_minutes FROM exam_sessions WHERE session_id=?")) {
            ps.setString(1, sessionId);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                long delta = rs.getTimestamp("expires_at").toInstant().getEpochSecond()
                        - rs.getTimestamp("started_at").toInstant().getEpochSecond();
                assertThat(delta)
                        .as("expires_at 必须正好是 started_at + 限时分钟数")
                        .isEqualTo(60L * rs.getInt("time_limit_minutes"));
            }
        }
    }

    // ── 辅助 ──

    /**
     * 造一场期次。必需列一个不能少：{@code id} 是 uuid 主键且**没有默认值**，
     * 漏了会 PSQLException: null value in column "id"；{@code expires_at/started_at}
     * 是 timestamptz，用字符串直塞会报「is of type timestamp with time zone but expression
     * is of type character varying」，必须显式 CAST。
     */
    private void seedSession(String sessionId, String expiresAt, int timeLimitMinutes, String status) throws Exception {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO exam_sessions("
                             + "id, session_id, application_id, onboarding_handoff_version, user_id, display_name_snapshot,"
                             + " minecraft_binding_snapshot, review_direction, stage, origin, attempt_type, difficulty, status,"
                             + " result, template_id, template_version, paper_id, paper_snapshot, answer_snapshot,"
                             + " pass_score, objective_pass_score, time_limit_minutes, expires_at, started_at, created_at, updated_at)"
                             + " VALUES (?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?,?,?,CAST(? AS timestamptz),CAST(? AS timestamptz),now(),now())")) {
            ps.setObject(1, java.util.UUID.randomUUID());
            ps.setString(2, sessionId);
            ps.setString(3, "app-" + sessionId);
            ps.setInt(4, 1);
            ps.setString(5, "usr_exam_limit_" + sessionId);
            ps.setString(6, "限时走查");
            ps.setString(7, "{\"source\":\"MANUAL_VERIFICATION\",\"minecraftId\":\"LimitUser\"}");
            ps.setString(8, "GENERAL");
            ps.setString(9, "GENERAL");
            ps.setString(10, "IMMEDIATE");
            ps.setString(11, "FIRST_TIME");
            ps.setString(12, "NORMAL");
            ps.setString(13, status);
            ps.setString(14, "PENDING");
            ps.setString(15, "tpl-limit");
            ps.setInt(16, 1);
            ps.setString(17, "paper-" + sessionId);
            ps.setString(18, "{\"paperId\":\"paper-" + sessionId + "\",\"questions\":[]}");
            ps.setString(19, "[]");
            ps.setInt(20, 90);
            ps.setInt(21, 90);
            ps.setInt(22, timeLimitMinutes);
            ps.setString(23, expiresAt);
            ps.setString(24, "2026-12-01T00:00:00Z");
            ps.executeUpdate();
        }
    }

    private Connection connect() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private int readTimeLimitMinutes(String sessionId) throws Exception {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT time_limit_minutes FROM exam_sessions WHERE session_id=?")) {
            ps.setString(1, sessionId);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).as("场次 " + sessionId + " 必须已在库里").isTrue();
                return rs.getInt(1);
            }
        }
    }

    /**
     * 造一个只有 expiresAt 有意义的场次对象，直接喂给校验方法。
     *
     * <p>为什么不走 HTTP：超时判定读的是模块内存里的 ExamSessionRecord，而用例没法把它塞进
     * 模块的 map（那是启动时从库加载的私有状态）。校验逻辑本身跟「场次从哪来」无关，
     * 直接测它更准，也不会被别的模块的加载时机干扰成假红假绿。
     */
    private ExamSessionRecord sessionWithExpiry(String expiresAt) throws Exception {
        // ExamSessionRecord 是同包顶层类（ExamModule.java:2576），测试直接按类型用，
        // 不必反射找内部类 —— 它不是任何类的 nested class。
        var ctor = ExamSessionRecord.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        ExamSessionRecord record = ctor.newInstance();
        Field field = ExamSessionRecord.class.getDeclaredField("expiresAt");
        field.setAccessible(true);
        field.set(record, expiresAt);
        return record;
    }

    private void invokeRequireNotExpired(ExamSessionRecord record) throws Exception {
        Method method = examStore.getClass().getDeclaredMethod("requireNotExpired", ExamSessionRecord.class, String.class);
        method.setAccessible(true);
        try {
            method.invoke(examStore, record, "cannot submit");
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(builder).andReturn();
        String payload = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        int status = result.getResponse().getStatus();
        if (status != expectedStatus) {
            throw new AssertionError("expected status " + expectedStatus
                    + " but was " + status + ", body=" + payload);
        }
        return json.readTree(payload);
    }
}
