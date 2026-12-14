package com.elexvx.humite.ingestion.upload;

import static com.elexvx.humite.ingestion.upload.BookUploadModels.MetadataCandidate;
import static com.elexvx.humite.ingestion.upload.BookUploadModels.MetadataDraft;

import java.util.List;

/** Outbound port for AI bibliographic candidate matching during book upload enrichment. */
public interface UploadAiMetadataPort {
    interface MatchResultView {
        List<MetadataCandidate> candidates();
        List<String> attemptedProviders();
        List<String> errors();
    }

    boolean hasAvailableProvider(String requestedId);
    MatchResultView match(MetadataDraft draft, List<MetadataCandidate> existing, String requestedId);
    MatchResultView match(MetadataDraft draft, List<MetadataCandidate> existing, String requestedId, boolean refresh);
}
