package cn.beiming.search;

import cn.beiming.community.CommunitySearchDocExporter;
import cn.beiming.content.ContentSearchDocExporter;
import cn.beiming.guide.GuideSearchDocExporter;
import cn.beiming.activity.ActivitySearchDocExporter;
import cn.beiming.changelog.ChangelogSearchDocExporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 官网全站搜索：把内容与帖子索引进 Lucene，再用中文单双字 + 拼音三形态去查。
 *
 * <p><b>为什么每次都重建索引</b>：全站公开内容现在是两位数，一次 deleteAll + upsertAll
 * 是毫秒级；换成增量同步要维护版本号、要处理删除、要在各模块的写路径上挂钩子，
 * 换来的收益为零。用「指纹」挡住没变化的重复重建：内容没改就不碰索引。
 * 等内容上千了再谈增量，那时再引入 updatedAt 游标。
 *
 * <p><b>分类名也进索引</b>（见 {@code indexDocs} 注释）：搜「指南」要能出所有指南类内容，
 * 哪怕那篇文章里没有「指南」两个字。这和云盘那边「不要把 kind 放进可检索字段」是
 * 相反的取舍 —— kind 每条都一样（文件/文件夹），进了索引就是噪音；分类名有区分度。
 */
@Service
public class SiteSearchService {

    private static final Logger log = LoggerFactory.getLogger(SiteSearchService.class);

    private final SearchIndex index;
    private final ContentSearchDocExporter content;
    private final CommunitySearchDocExporter community;
    private final GuideSearchDocExporter guide;
    /** 活动与更新日志：2026-12-14 补。此前 Cmd+K 搜活动名一条都出不来。 */
    private final ActivitySearchDocExporter activity;
    private final ChangelogSearchDocExporter changelog;
    /** 资源库：2026-12-14 补。同批第六个缺口，搜「整合包」一条都出不来。 */
    private final cn.beiming.resource.ResourceSearchDocExporter resource;

    private final Object rebuildLock = new Object();
    private volatile String builtFingerprint = null;

    public SiteSearchService(SearchIndex index,
                             ContentSearchDocExporter content,
                             CommunitySearchDocExporter community,
                             GuideSearchDocExporter guide,
                             ActivitySearchDocExporter activity,
                             ChangelogSearchDocExporter changelog,
                             cn.beiming.resource.ResourceSearchDocExporter resource) {
        this.index = index;
        this.content = content;
        this.community = community;
        this.guide = guide;
        this.activity = activity;
        this.changelog = changelog;
        this.resource = resource;
    }

    /** 搜索。返回按类型分好组的结果，前端直接渲染。 */
    public Map<String, Object> search(String keyword, int limitPerType) {
        String q = keyword == null ? "" : keyword.trim();
        Map<String, Object> out = new LinkedHashMap<>();
        if (q.isEmpty()) {
            out.put("keyword", "");
            out.put("total", 0);
            out.put("groups", List.of());
            return out;
        }

        List<SearchDoc> docs = collectDocs();
        ensureIndexed(docs);

        List<SearchIndex.Hit> hits = index.search(q, Math.max(1, Math.min(limitPerType, 50)) * 4);

        // 按 scope 分组保序：内容 → 帖子 → 其它（以后接活动/更新日志就自然落进来）
        List<String> order = List.of("content", "guide", "post", "activity", "changelog", "resource");
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (String scope : order) grouped.put(scope, new ArrayList<>());

        int total = 0;
        for (SearchIndex.Hit hit : hits) {
            SearchDoc doc = hit.doc();
            Map<String, Object> item = new LinkedHashMap<>(doc.payload());
            // scope 与 title 都是 Store.NO，只能从 payload 里读回
            String scope = Objects.toString(item.get("kind"), "content");
            item.putIfAbsent("title", doc.title());
            item.put("score", Math.round(hit.score() * 1000) / 1000.0);
            grouped.computeIfAbsent(scope, k -> new ArrayList<>()).add(item);
            total++;
        }

        List<Map<String, Object>> groups = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : grouped.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("scope", entry.getKey());
            group.put("items", entry.getValue());
            groups.add(group);
        }

        out.put("keyword", q);
        out.put("total", total);
        out.put("groups", groups);
        // 猜你想搜：一条都没命中时才给。词表不写死，从现有文档的标题/标签/分类名里现算，
        // 所以索引里有什么词，建议就跟着变，不会出现「建议了一个站内根本不存在的词」。
        out.put("suggestions", total == 0 ? suggest(q, docs) : List.of());
        return out;
    }

    /** 各模块导出 → 统一文档形状。以后接活动/更新日志只需在这里加一段。 */
    private List<SearchDoc> collectDocs() {
        long started = System.nanoTime();
        List<SearchDoc> docs = new ArrayList<>();

        for (Map<String, Object> row : content.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("body"));
            // 分类名与标签名进 extra：搜分类名要能命中整类
            putIfText(extra, "category", row.get("category"));
            putIfText(extra, "tags", joinList(row.get("tags")));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "content");
            // title / scope 在 Lucene 里是 Store.NO（只索引不存），命中后取不回来 ——
            // 所以正文标题也往 payload 里放一份，payload 是整串存下来的。
            payload.put("title", str(row.get("title")));
            payload.put("slug", row.get("slug"));
            payload.put("type", row.get("type"));
            payload.put("summary", row.get("summary"));
            payload.put("categoryName", row.get("category"));
            payload.put("url", "/announcements/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "content", extra, payload));
        }

        // 指南文章（2026-12-07 补）：此前只接了 content + community，
        // 指南 37 篇压根不在索引里，搜「全物品」这类正文词一条都出不来。
        for (Map<String, Object> row : guide.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("body"));
            // 分类名与标签名进 extra：搜「基础」「插件」这类分类词要能带出整类
            putIfText(extra, "category", row.get("category"));
            putIfText(extra, "tags", joinList(row.get("tags")));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "guide");
            payload.put("title", str(row.get("title")));
            payload.put("slug", row.get("slug"));
            payload.put("type", row.get("type"));
            payload.put("summary", row.get("summary"));
            payload.put("categoryName", row.get("category"));
            payload.put("tags", row.get("tags"));
            payload.put("updatedAt", row.get("updatedAt"));
            // 前端路由是 /guides/:id，此处 id 就是 guideId
            payload.put("url", "/guides/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "guide", extra, payload));
        }

        for (Map<String, Object> row : community.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("body"));
            // 帖子的话题标签就是「分类」：搜「公告」要能出所有带 #公告 的帖子
            putIfText(extra, "tags", joinList(row.get("tags")));
            putIfText(extra, "board", row.get("boardName"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "post");
            payload.put("title", str(row.get("title")));
            payload.put("summary", row.get("summary"));
            payload.put("boardId", row.get("boardId"));
            payload.put("boardName", row.get("boardName"));
            payload.put("tags", row.get("tags"));
            payload.put("url", "/community/posts/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "post", extra, payload));
        }

        // 活动（2026-12-14 补）：此前只接了 content/guide/post，活动名搜不到，
        // 而活动模块早就有公开列表接口，属于「能力在、索引没接」。
        for (Map<String, Object> row : activity.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("body"));
            putIfText(extra, "type", row.get("type"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "activity");
            payload.put("title", str(row.get("title")));
            payload.put("slug", row.get("slug"));
            payload.put("summary", row.get("summary"));
            payload.put("type", row.get("type"));
            payload.put("status", row.get("status"));
            payload.put("updatedAt", row.get("updatedAt"));
            payload.put("url", "/activities/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "activity", extra, payload));
        }

        // 更新日志（2026-12-14 补）：同一个缺口。
        for (Map<String, Object> row : changelog.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("body"));
            putIfText(extra, "version", row.get("versionName"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "changelog");
            payload.put("title", str(row.get("title")));
            payload.put("summary", row.get("summary"));
            payload.put("versionName", row.get("versionName"));
            payload.put("type", row.get("type"));
            payload.put("updatedAt", row.get("updatedAt"));
            payload.put("url", "/changelog/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "changelog", extra, payload));
        }

        // 资源库（2026-12-14 补）：同批第六个缺口。资源早就有公开列表接口，
        // 但不在索引里 —— Cmd+K 搜「整合包」「材质包」一条都出不来。
        // 分类名进 extra：搜「材质包」要能带出该分类下的全部资源，哪怕标题里没有这三个字。
        for (Map<String, Object> row : resource.exportDocs()) {
            String id = str(row.get("id"));
            if (id == null) continue;
            Map<String, String> extra = new LinkedHashMap<>();
            putIfText(extra, "summary", row.get("summary"));
            putIfText(extra, "body", row.get("description"));
            putIfText(extra, "category", row.get("category"));
            putIfText(extra, "type", row.get("type"));
            putIfText(extra, "tags", joinList(row.get("tags")));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", id);
            payload.put("kind", "resource");
            payload.put("title", str(row.get("title")));
            payload.put("slug", row.get("slug"));
            payload.put("summary", row.get("summary"));
            payload.put("type", row.get("type"));
            payload.put("categoryName", row.get("category"));
            payload.put("tags", row.get("tags"));
            payload.put("updatedAt", row.get("updatedAt"));
            // 前端路由 /resources/:id，此处 id 就是 resourceId
            payload.put("url", "/resources/" + id);

            docs.add(new SearchDoc(id, str(row.get("title")), "resource", extra, payload));
        }

        log.debug("站内搜索收集文档 {} 篇，用时 {} ms", docs.size(), (System.nanoTime() - started) / 1_000_000);
        return docs;
    }
    /**
     * 指纹没变就不重建。指纹取「id + 标题 + 附加文本」，漏掉正文改动的情况：
     * 正文改了指纹会变（body 在 extra 里），所以实际能覆盖。
     */
    private void ensureIndexed(List<SearchDoc> docs) {
        String fingerprint = fingerprint(docs);
        if (Objects.equals(fingerprint, builtFingerprint) && index.docCount() > 0) {
            return;
        }
        synchronized (rebuildLock) {
            if (Objects.equals(fingerprint, builtFingerprint) && index.docCount() > 0) {
                return;
            }
            index.deleteAll();
            index.upsertAll(docs);
            builtFingerprint = fingerprint;
            log.info("站内搜索索引重建：{} 篇", docs.size());
        }
    }

    private String fingerprint(List<SearchDoc> docs) {
        List<SearchDoc> sorted = new ArrayList<>(docs);
        sorted.sort(Comparator.comparing(SearchDoc::id));
        StringBuilder sb = new StringBuilder();
        for (SearchDoc doc : sorted) {
            sb.append(doc.id()).append('\u0001')
              .append(doc.title()).append('\u0001')
              .append(doc.extra()).append('\u0002');
        }
        return Integer.toHexString(sb.toString().hashCode()) + ":" + sorted.size();
    }

    private static String str(Object value) {
        if (value == null) return null;
        String s = value.toString();
        return s.isBlank() ? null : s;
    }

    private static void putIfText(Map<String, String> target, String key, Object value) {
        String s = str(value);
        if (s != null) target.put(key, s);
    }

    private static String joinList(Object value) {
        if (!(value instanceof List<?> list) || list.isEmpty()) return null;
        List<String> parts = new ArrayList<>();
        for (Object element : list) {
            String s = str(element);
            if (s != null) parts.add(s);
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    // ---------------- 猜你想搜 ----------------

    private static final int SUGGEST_LIMIT = 8;

    /** 候选词切分：标点、空白、间隔号都算分隔符（`2-原版群组服` 会被切成「原版群组服」）。 */
    private static final java.util.regex.Pattern CANDIDATE_SPLIT =
            java.util.regex.Pattern.compile("[\\s\\p{Punct}·、，。；：！？（）【】《》「」“”‘’]+");

    /**
     * 「猜你想搜」。三条路依次补，凑够 {@link #SUGGEST_LIMIT} 条就停：
     * <ol>
     *   <li>字面包含：用户搜「玩家」，给「玩家指南」这种更完整的词；</li>
     *   <li>同音/近音：用户打错字（「玩加」），按拼音对上原词；</li>
     *   <li>高频兜底：前两条都没有时，给站内出现次数≥2 的词，至少不至于空着。</li>
     * </ol>
     * 词表全部来自当前索引里的文档，所以不会建议站内不存在的东西。
     */
    private List<String> suggest(String q, List<SearchDoc> docs) {
        String lower = q.toLowerCase();
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (SearchDoc doc : docs) {
            addCandidate(doc.title(), freq);
            Object tags = doc.payload().get("tags");
            if (tags instanceof List<?> list) {
                for (Object tag : list) addCandidate(str(tag), freq);
            }
            addCandidate(str(doc.payload().get("categoryName")), freq);
            addCandidate(str(doc.payload().get("boardName")), freq);
        }
        freq.remove(lower);
        if (freq.isEmpty()) return List.of();

        List<String> out = new ArrayList<>();

        for (String term : freq.keySet()) {
            if (out.size() >= SUGGEST_LIMIT) break;
            if (term.contains(lower) || lower.contains(term)) out.add(term);
        }

        String qpy = Pinyin.full(lower);
        if (qpy.length() >= 3) {
            for (String term : freq.keySet()) {
                if (out.size() >= SUGGEST_LIMIT) break;
                if (out.contains(term)) continue;
                String py = Pinyin.full(term.toLowerCase());
                if (py.equals(qpy) || py.startsWith(qpy) || qpy.startsWith(py)) out.add(term);
            }
        }

        List<Map.Entry<String, Integer>> hot = new ArrayList<>(freq.entrySet());
        hot.sort((a, b) -> b.getValue() - a.getValue());
        for (Map.Entry<String, Integer> entry : hot) {
            if (out.size() >= SUGGEST_LIMIT) break;
            if (entry.getValue() < 2) continue;
            if (!out.contains(entry.getKey())) out.add(entry.getKey());
        }
        return out;
    }

    /**
     * 切候选词：按标点/空白切成整词，只留 2–12 字的纯中文或纯 ASCII 词。
     * <p>不用「双字滑窗」——那样会切出「组服」「版群」这种半个词，还会把标题里的
     * emoji 当成候选（实测搜「用户」时第一屏建议是 🌟🎮🚀🌊）。
     */
    private static void addCandidate(String text, Map<String, Integer> freq) {
        if (text == null || text.isBlank()) return;
        String cleaned = text.replaceAll("<[^>]+>", " ");
        for (String seg : CANDIDATE_SPLIT.split(cleaned)) {
            String s = seg.trim();
            if (s.length() < 2 || s.length() > 12) continue;
            if (s.matches("^[0-9.]+$")) continue;
            boolean pureCjk = s.codePoints()
                    .allMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
            boolean pureAscii = s.matches("^[A-Za-z0-9+#._-]+$");
            if (!pureCjk && !pureAscii) continue;
            freq.merge(pureAscii ? s.toLowerCase() : s, 1, Integer::sum);
        }
    }
}
