package cn.beiming.activity;

import cn.beiming.core.SiteEntry;
import cn.beiming.core.SiteEntrySource;
import org.springframework.stereotype.Component;

import java.util.List;

/** 把活动模块的公开条目暴露给 /sitemap.xml 与 /feed.xml，不暴露 store 内部结构。 */
@Component
public class ActivitySiteExporter implements SiteEntrySource {

    private final ActivityStore store;

    public ActivitySiteExporter(ActivityStore store) {
        this.store = store;
    }

    @Override
    public List<SiteEntry> siteEntries() {
        return store.siteEntries();
    }
}
