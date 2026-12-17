package cn.beiming.unifiedbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 指南通知的动作链接必须落在「能处理它」的那一端（2026-12-17）。
 *
 * <p>复现的线上现象：管理员消息中心点「去处理」进去是公开指南详情页
 * {@code /guides/<id>}，页面显示「这篇指南不存在，或还没有公开」。
 *
 * <p>根因：投稿提交后再发通知给管理员/协助者，但稿子此刻是 {@code PENDING_REVIEW}，
 * 公开详情只放行 {@code PUBLISHED} 且 {@code PUBLIC}，必得 {@code 404/43900}。
 * 而同一批的「指南有修改」「指南有撤回」「收到修正建议」都指向后台
 * {@code /admin/guides/<id>}（后台页有深链自动选中）。
 *
 * <p>这里锁住：投稿通知的 actionUrl 必须是 {@code /admin/guides/<guideId>}，
 * 且通知里出现在管理员收件箱、标题带「有新的指南投稿待审核」。
 */
@SpringBootTest(classes = UnifiedBackendServiceApplication.class)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GuideSubmitNotificationActionUrlTest {

    private static final String PASSWORD = "Password12345";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    @DisplayName("GUIDE-NOTIFY-URL：投稿待审通知的跳转是后台详情 /admin/guides/{guideId}，不是公开页 /guides/{guideId}")
    void submitNotificationActionUrlPointsToAdminGuideDetail() throws Exception {
        String run = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String userToken = login("user");
        String adminToken = login("admin");

        String slug = "notify-url-" + run;
        String title = "投稿跳转测试 " + run;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "JOIN_GUIDE");
        body.put("slug", slug);
        body.put("title", title);
        body.put("summary", "投稿摘要");
        body.put("body", "## 正文\n\n投稿正文内容。");
        body.put("categoryId", "cat-join");
        body.put("reason", "submit notification url test");

        JsonNode created = performJson(post("/api/v1/guides/me/articles")
                .header("Authorization", bearer(userToken)), body, 201);
        String guideId = created.at("/data/guideId").asText();
        assertThat(guideId).isNotBlank();

        performJson(patch("/api/v1/guides/me/articles/" + guideId + "/submit-review")
                .header("Authorization", bearer(userToken)),
                Map.of("reason", "请审核"), 200);

        // 公开详情此刻不得可见（这就是点 /guides/{id} 得 404/43900 的前提）
        MvcResult publicDetail = mvc.perform(get("/api/v1/guides/articles/" + guideId)).andReturn();
        assertThat(publicDetail.getResponse().getStatus())
                .as("PENDING_REVIEW 的投稿在公开详情应 404（43900），这就是 /guides/{id} 打不开的原因")
                .isEqualTo(404);

        // 管理员收件箱里应有这条投稿通知，跳转必须是后台详情
        JsonNode inbox = performJson(get("/api/v1/notifications/me")
                .param("sourceModule", "GUIDE").param("pageSize", "100")
                .header("Authorization", bearer(adminToken)), null, 200);
        JsonNode matched = null;
        for (JsonNode item : inbox.at("/data/items")) {
            String itemTitle = item.at("/title").asText("");
            if (itemTitle.contains(title)) {
                matched = item;
                break;
            }
        }
        assertThat(matched).as("管理员收件箱应收到「有新的指南投稿待审核：%s」", title).isNotNull();
        assertThat(matched.at("/title").asText()).isEqualTo("有新的指南投稿待审核：" + title);
        assertThat(matched.at("/actionUrl").asText())
                .as("投稿稿件未公开，跳公开页必 404；必须跳后台详情，和「指南有修改」同一口径")
                .isEqualTo("/admin/guides/" + guideId);
    }

    private String login(String username) throws Exception {
        JsonNode logged = performJson(post("/api/v1/auth/login"),
                Map.of("username", username, "password", PASSWORD), 200);
        return logged.at("/data/accessToken").asText();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, Object body, int statusCode) throws Exception {
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        MvcResult result = mvc.perform(builder.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(statusCode))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
}
