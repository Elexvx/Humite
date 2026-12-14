package com.elexvx.humite.catalog;

import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Outbound port for structured AI curation in catalog discovery. */
public interface CatalogAiCurationPort {
    interface StructuredOutputView {
        String provider();
        String model();
        JsonNode value();
    }

    boolean hasAvailableProvider(String requestedId);
    StructuredOutputView generateStructured(String systemPrompt, Map<String, Object> input) throws Exception;
}
