package cn.beiming.guide;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把指南库的「可检索快照」暴露给 search 包。
 *
 * <p>{@code GuideStore} 是包内类，跨包注入不了；这里只做一层转发，
 * 业务字段仍由 Store 决定，search 包不碰指南模块的内部结构。
 *
 * <p>2026-12-07 补：此前站内搜索只接了 content + community 两路，
 * 指南文章压根不在索引里 —— 花蝉搜「全物品」什么都搜不到就是这个原因。
 */
@Component
public class GuideSearchDocExporter implements cn.beiming.core.SiteEntrySource {

    private final GuideStore store;

    public GuideSearchDocExporter(GuideStore store) {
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
