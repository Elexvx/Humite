package com.elexvx.humite.catalog;

import java.util.List;

/** Read-only view of sampled book body text and total section count. */
public interface SampledBookTextView {
    List<? extends SampledPassageView> passages();
    int totalSections();
}
