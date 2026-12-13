package cn.beiming.activity;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把活动的「可检索快照」暴露给 search 包（2026-12-14 补）。
 *
 * <p>此前站内搜索只接了 content / guide / community 三路，活动压根不在索引里 ——
 * Cmd+K 里搜活动名一条都出不来，而后端 `/community/activities` 早就能列。
 *
 * <p>{@code ActivityStore} 是包内类，跨包注入不了；这里只做一层转发，
 * 业务字段仍由 Store 决定，search 包不碰活动模块的内部结构。
 */
@Component
public class ActivitySearchDocExporter implements cn.beiming.core.SiteEntrySource {

    private final ActivityStore store;

    public ActivitySearchDocExporter(ActivityStore store) {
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
