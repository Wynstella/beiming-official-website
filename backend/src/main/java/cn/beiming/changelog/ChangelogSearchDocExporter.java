package cn.beiming.changelog;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把更新日志的「可检索快照」暴露给 search 包（2026-12-14 补）。
 *
 * <p>同一个缺口：更新日志一直只在 sitemap 里，站内搜索看不到 ——
 * 玩家想搜「v1.20」或者某次改动说明，得自己翻列表。
 *
 * <p>{@code ChangelogStore} 是包内类，跨包注入不了，这里只做转发。
 */
@Component
public class ChangelogSearchDocExporter implements cn.beiming.core.SiteEntrySource {

    private final ChangelogStore store;

    public ChangelogSearchDocExporter(ChangelogStore store) {
        this.store = store;
    }

    public List<Map<String, Object>> exportDocs() {
        return store.indexDocs();
    }

    @Override
    public List<cn.beiming.core.SiteEntry> siteEntries() {
        return store.siteEntries();
    }
}
