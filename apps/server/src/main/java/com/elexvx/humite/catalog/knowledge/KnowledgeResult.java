package com.elexvx.humite.catalog.knowledge;

import java.util.List;

/** Provider-attributed result of body-text knowledge point extraction. */
public record KnowledgeResult(String providerId, List<KnowledgePoint> points) {}
