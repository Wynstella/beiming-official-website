package cn.beiming.auth;

import cn.beiming.core.BusinessCoreServiceApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 注册发码链路的加固契约测试（2026-12-17）。
 *
 * <p>修的问题：
 * <ul>
 *   <li>发码两个端点完全没有限流：任意人换邮箱就能无限刷我们的 SMTP 发骚扰邮件；</li>
 *   <li>{@code clientIp} 无条件信任 {@code X-Forwarded-For} 第一个地址 → 客户端自己带个
 *       随便编的头就能无限绕开注册限流（每 IP 5 次/10 分钟形同虚设）；</li>
 *   <li>前端反代 {@code StaticFileServer} 转发 {@code /api/**} 时不带任何客户端地址，
 *       后端看到的永远是反代容器 IP → 全站共用同一个注册限流桶（实测第 6 次就 44101）；</li>
 *   <li>注册里邮箱验证码在邀请码校验之前就被消费：邀请码填错一次，验证码也烧掉了；</li>
 *   <li>{@code /me/email/verify} 不检查目标邮箱是否已被其他账号占用。</li>
 * </ul>
 *
 * 契约见 docs/api-reference.md「auth 模块接口 → 邮箱验证码与自助改昵称」。
 */
@SpringBootTest(classes = BusinessCoreServiceApplication.class, properties = "server.port=8130")
class EmailCodeHardeningTest extends BusinessCoreAuthContractCases {

    @Test
    @DisplayName("EMAIL-SEND-001 注册发码按客户端地址限流：10 次后第 11 次 429/44103")
    void registrationCodeIsRateLimitedPerClient() throws Exception {
        for (int i = 0; i < 10; i++) {
            Map<String, Object> body = new HashMap<>();
            body.put("email", "1" + (300000000L + i) + "@qq.com");
            performJson(post("/api/v1/auth/email/code"), body, 503, 43121);
        }
        Map<String, Object> eleventh = new HashMap<>();
        eleventh.put("email", "1300000010@qq.com");
        performJson(post("/api/v1/auth/email/code"), eleventh, 429, 44103);

        // 换个客户端地址是另一个桶，不受连坐
        Map<String, Object> other = new HashMap<>();
        other.put("email", "1300000011@qq.com");
        performJson(post("/api/v1/auth/email/code").header("X-Forwarded-For", "203.0.113.55"),
                other, 503, 43121);
    }

    @Test
    @DisplayName("EMAIL-SEND-002 登录态发码按用户限流：10 次后第 11 次 429/44103，换用户不受影响")
    void authenticatedCodeIsRateLimitedPerUser() throws Exception {
        String userToken = login("user");
        String helperToken = login("helper");
        for (int i = 0; i < 10; i++) {
            Map<String, Object> body = new HashMap<>();
            body.put("email", "1" + (310000000L + i) + "@qq.com");
            performJson(post("/api/v1/auth/me/email/code").header("Authorization", "Bearer " + userToken),
                    body, 503, 43121);
        }
        Map<String, Object> eleventh = new HashMap<>();
        eleventh.put("email", "1310000010@qq.com");
        performJson(post("/api/v1/auth/me/email/code").header("Authorization", "Bearer " + userToken),
                eleventh, 429, 44103);

        Map<String, Object> otherUser = new HashMap<>();
        otherUser.put("email", "1310000011@qq.com");
        performJson(post("/api/v1/auth/me/email/code").header("Authorization", "Bearer " + helperToken),
                otherUser, 503, 43121);
    }

    @Test
    @DisplayName("EMAIL-SEND-003 公网直连伪造 X-Forwarded-For 第一个地址不能绕开限流")
    void spoofedForwardedForFromPublicPeerIsIgnored() throws Exception {
        // 客户端从公网地址直连后端：X-Forwarded-For 是它自己写的，不可信，一律按 TCP 对端计
        for (int i = 0; i < 10; i++) {
            Map<String, Object> body = new HashMap<>();
            body.put("email", "1" + (320000000L + i) + "@qq.com");
            performJson(post("/api/v1/auth/email/code")
                            .header("X-Forwarded-For", "198.51.100." + (i + 1))
                            .with(remoteAddr("8.8.8.8")),
                    body, 503, 43121);
        }
        Map<String, Object> eleventh = new HashMap<>();
        eleventh.put("email", "1320000010@qq.com");
        performJson(post("/api/v1/auth/email/code")
                        .header("X-Forwarded-For", "203.0.113.99")
                        .with(remoteAddr("8.8.8.8")),
                eleventh, 429, 44103);
    }

    @Test
    @DisplayName("EMAIL-SEND-004 经本机反代时取 XFF 最后一个地址（反代追加的那个），不是第一个")
    void trustedProxyUsesLastForwardedHop() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "1.2.3.4, 203.0.113.7");
        assertThat(AuthStore.clientIp(request)).isEqualTo("203.0.113.7");

        MockHttpServletRequest publicPeer = new MockHttpServletRequest();
        publicPeer.setRemoteAddr("8.8.8.8");
        publicPeer.addHeader("X-Forwarded-For", "1.2.3.4, 203.0.113.7");
        assertThat(AuthStore.clientIp(publicPeer)).isEqualTo("8.8.8.8");

        MockHttpServletRequest privatePeer = new MockHttpServletRequest();
        privatePeer.setRemoteAddr("172.18.0.4");
        privatePeer.addHeader("X-Forwarded-For", "203.0.113.7");
        assertThat(AuthStore.clientIp(privatePeer)).isEqualTo("203.0.113.7");
    }

    @Test
    @DisplayName("REGISTER-ORDER-001 邀请码无效/耗尽不会烧掉邮箱验证码")
    void invitationFailureDoesNotConsumeEmailCode() throws Exception {
        String email = "1330000001@qq.com";
        store.seedEmailCodeForTests(email, "123456");

        Map<String, Object> badInvite = new HashMap<>();
        badInvite.put("invitationCode", "NONE-CODE-1");
        badInvite.put("username", "order_user_1");
        badInvite.put("password", "Password12345");
        badInvite.put("displayName", "order_user_1");
        badInvite.put("email", email);
        badInvite.put("emailCode", "123456");
        performJson(post("/api/v1/auth/register"), badInvite, 404, 43101);

        // 同一个验证码还能接着用
        Map<String, Object> good = new HashMap<>(badInvite);
        good.put("invitationCode", "PLAYER-CODE-1");
        performJson(post("/api/v1/auth/register"), good, 201);
    }

    @Test
    @DisplayName("EMAIL-VERIFY-OCCUPY-001 换绑目标邮箱已被其他账号占用返回 409/43118")
    void verifyRejectsEmailOccupiedByAnotherAccount() throws Exception {
        String otherEmail = "1330000002@qq.com";
        // 另一个账号先占用：用种子码走注册拿到账号
        store.seedEmailCodeForTests(otherEmail, "654321");
        Map<String, Object> reg = new HashMap<>();
        reg.put("invitationCode", "PLAYER-CODE-1");
        reg.put("username", "occupier1");
        reg.put("password", "Password12345");
        reg.put("displayName", "occupier1");
        reg.put("email", otherEmail);
        reg.put("emailCode", "654321");
        performJson(post("/api/v1/auth/register"), reg, 201);

        // user 拿到同一邮箱的验证码（模拟发码后对方先注册的竞态），verify 必须拒
        String userToken = login("user");
        store.seedEmailCodeForTests(otherEmail, "111111");
        Map<String, Object> verify = new HashMap<>();
        verify.put("email", otherEmail);
        verify.put("code", "111111");
        performJson(post("/api/v1/auth/me/email/verify").header("Authorization", "Bearer " + userToken),
                verify, 409, 43118);

        // 没被消费：再提交仍是占用冲突，而不是「没有待验证码」
        Map<String, Object> again = new HashMap<>(verify);
        again.put("code", "222222");
        performJson(post("/api/v1/auth/me/email/verify").header("Authorization", "Bearer " + userToken),
                again, 409, 43118);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor remoteAddr(String addr) {
        return request -> {
            request.setRemoteAddr(addr);
            return request;
        };
    }
}
