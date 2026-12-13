package cn.beiming.core;

import java.util.List;

/** 各模块向站点地图 / RSS 贡献自己的公开条目。实现放在各自模块包里，跨模块不互相 import。 */
public interface SiteEntrySource {

    List<SiteEntry> siteEntries();
}
