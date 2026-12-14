package cn.beiming.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 资源库接入站内搜索的验收（2026-12-14）。
 *
 * <p>三个断言点，缺一条这个接入就是假的：
 * <ol>
 *   <li>资源真能搜到 —— 否则「接进索引」只是一句注释；</li>
 *   <li>分组里有 resource 这个 scope —— 前端按 scope 分栏渲染，scope 不对就落到别的栏；</li>
 *   <li>ADMIN_ONLY 的资源搜不到 —— 索引过滤口径必须与公开列表一致，否则搜出来点进去 404。</li>
 * </ol>
 *
 * <p>种子数据里 {@code res-public-client}（PUBLIC + PUBLISHED）和
 * {@code res-admin}（ADMIN_ONLY + PUBLISHED）是现成的一对正反例。
 *
 * <p><b>为什么用 UnifiedBackendServiceApplication 而不是 BusinessCoreServiceApplication</b>：
 * 组件扫描是白名单，测试主类 {@code cn.beiming.core.BusinessCoreServiceApplication} 的
 * basePackages 里没有 {@code cn.beiming.search} —— 用它启动，SiteSearchController 根本不存在，
 * /api/v1/search 直接 404（本轮实测踩到，三条断言全挂在 404 上，看着像功能没做，
 * 其实只是主类选错）。全量搜索只在统一后端里装配。
 */
@SpringBootTest(classes = cn.beiming.unifiedbackend.UnifiedBackendServiceApplication.class,
        properties = {"server.port=8137"})
@AutoConfigureMockMvc
class ResourceSearchDocIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    @DisplayName("公开资源能被站内搜索搜到，且归在 resource 分组下")
    void publicResourceIsSearchableAndGroupedAsResource() throws Exception {
        JsonNode data = search("public-client");

        Set<String> scopes = scopesOf(data);
        assertThat(scopes).as("分组里必须有 resource，否则前端没有栏目可以放它").contains("resource");

        Set<String> ids = idsOfScope(data, "resource");
        assertThat(ids)
                .as("res-public-client 是 PUBLIC + PUBLISHED 的种子资源，必须出现在 resource 分组")
                .contains("res-public-client");
    }

    @Test
    @DisplayName("resource 分组的条目带 url，指向 /resources/{id}")
    void resourceHitCarriesClickableUrl() throws Exception {
        JsonNode data = search("public-client");
        JsonNode hit = itemInScope(data, "resource", "res-public-client");
        assertThat(hit).as("res-public-client 必须能定位到").isNotNull();
        assertThat(hit.get("url").asText())
                .as("url 要能和 routes.ts 的 RESOURCE_DETAIL（/resources/:id）对上，否则点进去 404")
                .isEqualTo("/resources/res-public-client");
    }

    @Test
    @DisplayName("ADMIN_ONLY 的资源不得进索引：搜得到就等于公开了后台资源")
    void adminOnlyResourceIsNotIndexed() throws Exception {
        // 直接用 slug 搜。若索引里没有它，任何分组都不会出现这个 id。
        JsonNode data = search("admin-pack");
        Set<String> allIds = new LinkedHashSet<>();
        for (JsonNode group : data.at("/groups")) {
            for (JsonNode item : group.at("/items")) {
                allIds.add(item.path("id").asText());
            }
        }
        assertThat(allIds)
                .as("res-admin 是 ADMIN_ONLY，公开详情接口对它返回 404，索引里也绝不能有 —— "
                        + "搜得到、点进去 404，是比搜不到更糟的体验")
                .doesNotContain("res-admin");
    }

    // ---------------- helpers ----------------

    private JsonNode search(String keyword) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/search")
                        .param("q", keyword)
                        .param("limit", "20"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asInt()).as("搜索接口的公共信封").isEqualTo(0);
        return body.path("data");
    }

    private Set<String> scopesOf(JsonNode data) {
        Set<String> scopes = new LinkedHashSet<>();
        for (JsonNode group : data.at("/groups")) {
            scopes.add(group.path("scope").asText());
        }
        return scopes;
    }

    private Set<String> idsOfScope(JsonNode data, String scope) {
        Set<String> ids = new LinkedHashSet<>();
        for (JsonNode group : data.at("/groups")) {
            if (!scope.equals(group.path("scope").asText())) continue;
            for (JsonNode item : group.at("/items")) {
                ids.add(item.path("id").asText());
            }
        }
        return ids;
    }

    private JsonNode itemInScope(JsonNode data, String scope, String id) {
        for (JsonNode group : data.at("/groups")) {
            if (!scope.equals(group.path("scope").asText())) continue;
            for (JsonNode item : group.at("/items")) {
                if (id.equals(item.path("id").asText())) return item;
            }
        }
        return null;
    }
}
