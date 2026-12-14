package com.elexvx.humite.catalog;

/** Outbound port for reading sampled body text and embedded bibliography from stored book files. */
public interface CatalogBookTextPort {
    SampledBookTextView sample(BookFile file) throws Exception;
    void verify(BookFile file) throws Exception;
    BibliographySourceView bibliography(BookFile file) throws Exception;
}
