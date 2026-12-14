package cn.beiming.resource;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把资源库的「可检索快照」暴露给 search 包（2026-12-14 补）。
 *
 * <p>同一个缺口第三次出现：内容/指南/帖子/活动/更新日志都接进站内搜索了，
 * 资源库一直只在 sitemap 里 —— Cmd+K 搜「整合包」「材质包」一条资源都出不来，
 * 而 {@code GET /resources} 早就能列。
 *
 * <p>{@code ResourceStore} 是包内类，跨包注入不了；这里只做一层转发，
 * 检索字段的取舍仍由 Store 决定，search 包不碰资源模块的内部结构。
 *
 * <p>过滤口径（只导出公开可见的、已发布的）在 {@code ResourceStore.indexDocs()} 里，
 * 与公开列表接口同一套判定 —— 索引里有的，点进去一定不 404。
 */
@Component
public class ResourceSearchDocExporter implements cn.beiming.core.SiteEntrySource {

    private final ResourceStore store;

    public ResourceSearchDocExporter(ResourceStore store) {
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
