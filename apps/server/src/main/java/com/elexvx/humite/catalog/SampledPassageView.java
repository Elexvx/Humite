package com.elexvx.humite.catalog;

/** Read-only view of a sampled body-text passage with its source locator. */
public interface SampledPassageView {
    String locator();
    String text();
}
