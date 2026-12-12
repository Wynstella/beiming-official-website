package cn.beiming.guide;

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

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 用户投稿：`/api/v1/guides/me/articles`。
 *
 * 这组端点的意义是「普通成员能写稿但不能自己把自己放上线」。测试要钉住三件事：
 * 建出来一定是 DRAFT、提交后进 PENDING_REVIEW、以及两道越权（自审、改别人的）都被挡住。
 */
@SpringBootTest(classes = cn.beiming.portalcore.PortalCoreServiceApplication.class,
        properties = {"server.port=8134", "portal-core.test-controls.enabled=true"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GuideMyArticlesTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("没登录不能建稿")
    void anonymousCannotCreate() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/guides/me/articles")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body("anon-draft")))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("普通成员建稿是 DRAFT，提交后进 PENDING_REVIEW")
    void memberDraftsThenSubmits() throws Exception {
        JsonNode created = create("user-token", "member-flow-1");
        assertThat(created.path("data").path("status").asText()).isEqualTo("DRAFT");
        String guideId = created.path("data").path("guideId").asText();
        assertThat(guideId).startsWith("guide-");

        MvcResult submitted = mvc.perform(patch("/api/v1/guides/me/articles/" + guideId + "/submit-review")
                .header("Authorization", "Bearer user-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "投稿完成，请审核")))).andReturn();
        assertThat(submitted.getResponse().getStatus()).isEqualTo(200);
        JsonNode after = objectMapper.readTree(submitted.getResponse().getContentAsString());
        assertThat(after.path("data").path("status").asText()).isEqualTo("PENDING_REVIEW");

        // 我的投稿里能看到它
        MvcResult mine = mvc.perform(get("/api/v1/guides/me/articles")
                .header("Authorization", "Bearer user-token")).andReturn();
        assertThat(mine.getResponse().getStatus()).isEqualTo(200);
        JsonNode list = objectMapper.readTree(mine.getResponse().getContentAsString());
        boolean found = false;
        for (JsonNode item : list.path("data").path("items")) {
            if (guideId.equals(item.path("guideId").asText())) found = true;
        }
        assertThat(found).as("稿件应该出现在作者自己的投稿列表里").isTrue();
    }

    @Test
    @DisplayName("新建草稿的时间戳是当下，不能吃 seed 的常量时间")
    void createdDraftCarriesRealTimestamps() throws Exception {
        JsonNode created = create("user-token", "timestamp-check-1");
        String createdAt = created.path("data").path("createdAt").asText();
        String updatedAt = created.path("data").path("updatedAt").asText();

        // GuideArticle 的字段默认值是 2026-05-20 / 2026-05-30（给种子用的）。
        // articleFromBody 一度没显式设时间，于是每条新投稿在「我的投稿」里都显示成 5 月。
        assertThat(createdAt).as("createdAt 不能是种子默认值").isNotEqualTo("2026-05-20T00:00:00Z");
        assertThat(updatedAt).as("updatedAt 不能是种子默认值").isNotEqualTo("2026-05-30T00:00:00Z");

        // 用「离现在不到 1 小时」兜住，不写死日期，免得测试跟着日历过期
        Instant stamp = Instant.parse(createdAt);
        assertThat(Duration.between(stamp, Instant.now()).abs().toMinutes())
                .as("createdAt 应该是刚才这一刻").isLessThan(60);
    }

    @Test
    @DisplayName("普通成员不能自己审自己的稿")
    void memberCannotApproveOwn() throws Exception {
        JsonNode created = create("user-token", "member-flow-2");
        String guideId = created.path("data").path("guideId").asText();
        mvc.perform(patch("/api/v1/guides/me/articles/" + guideId + "/submit-review")
                .header("Authorization", "Bearer user-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "提交审核")))).andReturn();

        MvcResult approve = mvc.perform(patch("/api/v1/guides/admin/articles/" + guideId + "/approve")
                .header("Authorization", "Bearer user-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("reason", "想自己过审")))).andReturn();
        assertThat(approve.getResponse().getStatus()).isEqualTo(403);
        JsonNode body = objectMapper.readTree(approve.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(42001);
    }

    @Test
    @DisplayName("改别人的稿回 43903，不是 403 通用拒绝")
    void cannotEditOthersDraft() throws Exception {
        JsonNode created = create("admin-token", "admin-owned-1");
        String guideId = created.path("data").path("guideId").asText();

        MvcResult patchResult = mvc.perform(patch("/api/v1/guides/me/articles/" + guideId)
                .header("Authorization", "Bearer user-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("title", "偷偷改标题", "reason", "越权测试")))).andReturn();
        assertThat(patchResult.getResponse().getStatus()).isEqualTo(403);
        JsonNode body = objectMapper.readTree(patchResult.getResponse().getContentAsString());
        assertThat(body.path("code").asInt()).isEqualTo(43903);
    }

    private JsonNode create(String token, String slug) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/guides/me/articles")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body(slug)))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private Map<String, Object> body(String slug) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "JOIN_GUIDE");
        body.put("slug", slug);
        body.put("title", "成员投稿 " + slug);
        body.put("summary", "成员投稿的摘要");
        body.put("body", "## 正文\n\n成员投稿正文。");
        body.put("categoryId", "cat-join");
        body.put("reason", "投稿测试");
        return body;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
