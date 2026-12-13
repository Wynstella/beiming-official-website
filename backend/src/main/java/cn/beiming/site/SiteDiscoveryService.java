package cn.beiming.site;

import cn.beiming.core.SiteEntry;
import cn.beiming.core.SiteEntrySource;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 汇总各模块的公开条目。
 *
 * <p><b>为什么用 ApplicationContext 现取</b>：各模块之间已经存在 Spring 构造器依赖图，
 * 如果在构造器里直接注入 {@code List<SiteEntrySource>}，sitemap 会成为新的跨模块边，
 * 稍微多一点就可能成环（本项目 2026-12-05 已踩过一次）。ApplicationContext 是容器自身，
 * 注入它不产生业务依赖边，取 bean 推迟到调用时。
 */
@Service
public class SiteDiscoveryService {

    private final ApplicationContext context;

    public SiteDiscoveryService(ApplicationContext context) {
        this.context = context;
    }

    public List<SiteEntry> entries() {
        Map<String, SiteEntry> deduped = new LinkedHashMap<>();
        for (SiteEntrySource source : context.getBeansOfType(SiteEntrySource.class).values()) {
            for (SiteEntry entry : source.siteEntries()) {
                if (entry == null || entry.path() == null || entry.path().isBlank()) continue;
                deduped.putIfAbsent(entry.path(), entry);
            }
        }
        List<SiteEntry> items = new ArrayList<>(deduped.values());
        items.sort(Comparator.comparing(SiteEntry::updatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return items;
    }
}
