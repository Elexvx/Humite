package com.elexvx.humite.catalog;

import java.util.List;

/** Read-only view of bibliographic fields extracted directly from a book file. */
public interface BibliographySourceView {
    String description();
    String authorBiography();
    String tableOfContents();
    List<String> subjectCodes();
}
