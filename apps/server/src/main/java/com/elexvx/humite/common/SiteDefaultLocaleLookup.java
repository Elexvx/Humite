package com.elexvx.humite.common;

/** Port for resolving site-wide default language without coupling common to users. */
public interface SiteDefaultLocaleLookup {
    HasDefaultLanguage current();
}
