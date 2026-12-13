package cn.beiming.site;

import cn.beiming.core.SiteEntry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 站点级发现入口：/sitemap.xml、/robots.txt、/feed.xml。
 *
 * <p>这三个路径必须在站点根，不能挂在 /api/v1 下 —— 爬虫和 RSS 阅读器只认根路径。
 * 它们不参与业务契约，也不需要登录。
 */
@RestController
public class SiteDiscoveryController {

    private static final DateTimeFormatter RFC_1123 =
            DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC);

    private final SiteDiscoveryService service;
    private final String baseUrl;

    public SiteDiscoveryController(SiteDiscoveryService service,
                                   @Value("${beiming.site.base-url:https://beiming.games}") String baseUrl) {
        this.service = service;
        this.baseUrl = trimTrailingSlash(baseUrl);
    }

    @GetMapping(value = "/sitemap.xml", produces = "application/xml;charset=UTF-8")
    public String sitemap() {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        appendUrl(xml, "/", null);
        for (SiteEntry entry : service.entries()) {
            appendUrl(xml, entry.path(), entry.updatedAt());
        }
        xml.append("</urlset>\n");
        return xml.toString();
    }

    @GetMapping(value = "/robots.txt", produces = "text/plain;charset=UTF-8")
    public String robots() {
        return "User-agent: *\n"
                + "Allow: /\n"
                + "Disallow: /admin\n"
                + "Disallow: /me\n"
                + "Disallow: /ops\n"
                + "Disallow: /api/\n"
                + "\n"
                + "Sitemap: " + baseUrl + "/sitemap.xml\n";
    }

    @GetMapping(value = "/feed.xml", produces = "application/rss+xml;charset=UTF-8")
    public String feed() {
        List<SiteEntry> items = service.entries().stream().limit(20).toList();
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<rss version=\"2.0\"><channel>\n");
        xml.append("<title>").append(escape("北冥 · 站点更新")).append("</title>\n");
        xml.append("<link>").append(escape(baseUrl + "/")).append("</link>\n");
        xml.append("<description>").append(escape("指南、公告与更新日志的最新内容")).append("</description>\n");
        xml.append("<language>zh-CN</language>\n");
        for (SiteEntry entry : items) {
            xml.append("<item>\n");
            xml.append("<title>").append(escape(entry.title() == null ? entry.path() : entry.title())).append("</title>\n");
            xml.append("<link>").append(escape(baseUrl + entry.path())).append("</link>\n");
            xml.append("<guid isPermaLink=\"true\">").append(escape(baseUrl + entry.path())).append("</guid>\n");
            if (entry.summary() != null) {
                xml.append("<description>").append(escape(entry.summary())).append("</description>\n");
            }
            if (entry.updatedAt() != null) {
                try {
                    xml.append("<pubDate>").append(RFC_1123.format(Instant.parse(entry.updatedAt()))).append("</pubDate>\n");
                } catch (Exception ignored) {
                    // 模块给的不是标准 ISO 时间就跳过 pubDate，不让整条 feed 失败
                }
            }
            xml.append("</item>\n");
        }
        xml.append("</channel></rss>\n");
        return xml.toString();
    }

    private void appendUrl(StringBuilder xml, String path, String lastmod) {
        xml.append("<url><loc>").append(escape(baseUrl + path)).append("</loc>");
        if (lastmod != null && !lastmod.isBlank()) {
            xml.append("<lastmod>").append(escape(lastmod)).append("</lastmod>");
        }
        xml.append("</url>\n");
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
