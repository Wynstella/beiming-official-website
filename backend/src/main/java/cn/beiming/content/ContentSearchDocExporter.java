package cn.beiming.content;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 把内容库的「可检索快照」暴露给 search 包。
 *
 * <p>{@code ContentStore} 是包内类、字段私有，跨包注入不了；这里只做一层转发，
 * 业务字段仍由 Store 决定，search 包不碰内容模块的内部结构。
 */
@Component
public class ContentSearchDocExporter implements cn.beiming.core.SiteEntrySource {

    private final ContentStore store;

    public ContentSearchDocExporter(ContentStore store) {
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
