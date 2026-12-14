package com.elexvx.humite.catalog.knowledge;

import java.util.List;

/** Outbound port for AI-assisted knowledge extraction and source-grounded evidence verification. */
public interface KnowledgeAiPort {
    boolean hasAvailableProvider(String requestedId);
    KnowledgeResult extractKnowledge(List<KnowledgePassage> passages) throws Exception;
    List<KnowledgePoint> verifyKnowledgeSelection(List<KnowledgePoint> points, List<KnowledgePassage> passages);
}
