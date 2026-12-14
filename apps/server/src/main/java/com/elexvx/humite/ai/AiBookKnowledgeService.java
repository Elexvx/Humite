package com.elexvx.humite.ai;

import com.elexvx.humite.auth.RolePermissionService;
import com.elexvx.humite.catalog.BookRepository;
import com.elexvx.humite.catalog.knowledge.KnowledgeDraft;
import com.elexvx.humite.catalog.knowledge.KnowledgePassage;
import com.elexvx.humite.catalog.knowledge.KnowledgeResult;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.filemanagement.infrastructure.KnowledgeTextGateway;
import com.elexvx.humite.ingestion.upload.BookUploadService;
import com.elexvx.humite.users.HumiteUser;
import java.security.Principal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Consent-based knowledge point preview. This service never writes graph or metadata state. */
@Service
public class AiBookKnowledgeService {
    private final AiMetadataService ai;
    private final AiBookSourceSupport sources;
    private final HumiteMessages messages;

    public AiBookKnowledgeService(AiMetadataService ai, RolePermissionService permissions, BookRepository books,
                                  KnowledgeTextGateway text, BookUploadService uploads) {
        this(ai, permissions, books, text, uploads, (HumiteMessages) null);
    }

    @Autowired
    public AiBookKnowledgeService(AiMetadataService ai, RolePermissionService permissions, BookRepository books,
                                  KnowledgeTextGateway text, BookUploadService uploads,
                                  ObjectProvider<HumiteMessages> messagesProvider) {
        this(ai, permissions, books, text, uploads,
                messagesProvider == null ? null : messagesProvider.getIfAvailable());
    }

    AiBookKnowledgeService(AiMetadataService ai, RolePermissionService permissions, BookRepository books,
                           KnowledgeTextGateway text, BookUploadService uploads, HumiteMessages messages) {
        this.ai = ai;
        this.sources = new AiBookSourceSupport(permissions, books, text, uploads);
        this.messages = messages != null ? messages : HumiteMessages.defaultInstance();
    }

    public KnowledgeDraft generate(AiBookSourceSupport.SourceRequest input, Principal principal) throws Exception {
        if (!input.consent()) throw ApiException.localizedBadRequest("AI_CONSENT_REQUIRED", "error.ai.consent_required.body");
        HumiteUser actor = sources.authorize(input.source(), principal);
        AiBookSourceSupport.Attempt attempt = sources.acquire(actor.id());
        try {
            if (!ai.hasAvailableProvider(null)) {
                throw ApiException.localizedBadRequest("AI_UNAVAILABLE", "error.ai.unavailable");
            }
            AiBookSourceSupport.LoadedSource source = load(input, principal);
            if (source.sample().passages().isEmpty()) {
                throw ApiException.localizedBadRequest("AI_SOURCE_EMPTY", "error.ai.source_empty");
            }
            var passages = source.sample().passages().stream()
                    .map(passage -> new KnowledgePassage(passage.locator(), passage.text())).toList();
            KnowledgeResult generated = ai.extractKnowledge(passages);

            sources.authorize(input.source(), principal);
            AiBookSourceSupport.LoadedSource current = load(input, principal);
            if (!source.version().equals(current.version())) {
                throw ApiException.localizedConflict("AI_SOURCE_CHANGED", "error.ai.source_changed.knowledge");
            }
            return new KnowledgeDraft(generated.points(), source.fingerprint(), source.sample().passages().size(),
                    Math.max(source.sample().totalSections(), source.sample().passages().size()), generated.providerId());
        } finally {
            sources.release(actor.id(), attempt);
        }
    }

    private AiBookSourceSupport.LoadedSource load(AiBookSourceSupport.SourceRequest input, Principal principal) throws Exception {
        return sources.load(input.source(), input.id(), principal, true,
                "error.ai.source_changed.knowledge_upload", "error.ai.source_changed.knowledge");
    }
}
