package com.elexvx.humite.catalog.knowledge;

/** Verified excerpt-backed knowledge point extracted from book body text. */
public record KnowledgePoint(String name, String quote, String locator) {}
