package cn.beiming.changelog;

import cn.beiming.core.SiteEntry;
import cn.beiming.core.SiteEntrySource;
import org.springframework.stereotype.Component;

import java.util.List;

/** 把更新日志模块的公开条目暴露给 /sitemap.xml 与 /feed.xml。 */
@Component
public class ChangelogSiteExporter implements SiteEntrySource {

    private final ChangelogStore store;

    public ChangelogSiteExporter(ChangelogStore store) {
        this.store = store;
    }

    @Override
    public List<SiteEntry> siteEntries() {
        return store.siteEntries();
    }
}
