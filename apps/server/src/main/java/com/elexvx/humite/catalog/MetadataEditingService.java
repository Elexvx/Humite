package com.elexvx.humite.catalog;

import com.elexvx.humite.catalog.knowledge.KnowledgeDraft;
import com.elexvx.humite.catalog.knowledge.KnowledgeDraftService;
import com.elexvx.humite.catalog.terms.MetadataTermService;
import com.elexvx.humite.common.HumiteMessages;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MetadataEditingService {
    private final BookMetadataRepository metadata;
    private final DisplayCatalogService display;
    private final BookTitleSyncPort filenames;
    private final KnowledgeDraftService knowledgeDrafts;
    private final MetadataTermService terms;
    private final HumiteMessages messages;

    @Autowired
    public MetadataEditingService(BookMetadataRepository metadata, DisplayCatalogService display,
                                  BookTitleSyncPort filenames,
                                  KnowledgeDraftService knowledgeDrafts,
                                  MetadataTermService terms,
                                  ObjectProvider<HumiteMessages> messagesProvider) {
        this(metadata, display, filenames, knowledgeDrafts, terms,
                messagesProvider == null ? null : messagesProvider.getIfAvailable());
    }

    public MetadataEditingService(BookMetadataRepository metadata, DisplayCatalogService display,
                                  BookTitleSyncPort filenames,
                                  KnowledgeDraftService knowledgeDrafts,
                                  MetadataTermService terms) {
        this(metadata, display, filenames, knowledgeDrafts, terms, (HumiteMessages) null);
    }

    MetadataEditingService(BookMetadataRepository metadata, DisplayCatalogService display,
                           BookTitleSyncPort filenames,
                           KnowledgeDraftService knowledgeDrafts,
                           MetadataTermService terms,
                           HumiteMessages messages) {
        this.metadata = metadata;
        this.display = display;
        this.filenames = filenames;
        this.knowledgeDrafts = knowledgeDrafts;
        this.terms = terms;
        this.messages = messages != null ? messages : HumiteMessages.defaultInstance();
    }

    public MetadataEditingService(BookMetadataRepository metadata, DisplayCatalogService display,
                                  BookTitleSyncPort filenames,
                                  KnowledgeDraftService knowledgeDrafts) {
        this(metadata, display, filenames, knowledgeDrafts, null);
    }

    public MetadataEditingService(BookMetadataRepository metadata, DisplayCatalogService display,
                                  BookTitleSyncPort filenames) {
        this(metadata, display, filenames, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(UUID bookId, BookMetadataRepository.MetadataPatch patch, Boolean publiclyVisible, Principal principal) {
        update(bookId, patch, publiclyVisible, null, null, principal);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(UUID bookId, BookMetadataRepository.MetadataPatch patch, Boolean publiclyVisible,
                       KnowledgeDraft knowledgeDraft, Principal principal) {
        update(bookId, patch, publiclyVisible, knowledgeDraft, null, principal);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(UUID bookId, BookMetadataRepository.MetadataPatch patch, Boolean publiclyVisible,
                       KnowledgeDraft knowledgeDraft, List<String> knowledgeTerms, Principal principal) {
        update(bookId, patch, publiclyVisible, knowledgeDraft, knowledgeTerms, principal, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(UUID bookId, BookMetadataRepository.MetadataPatch patch, Boolean publiclyVisible,
                       KnowledgeDraft knowledgeDraft, List<String> knowledgeTerms, Principal principal,
                       boolean skipRenameOnConflict) {
        BookMetadataRepository.MetadataPatch normalized = terms == null ? patch : terms.canonicalizeMetadataTerms(patch);
        metadata.update(bookId, normalized);
        if (publiclyVisible != null) display.setVisibility(bookId, publiclyVisible, principal);
        if (terms != null) {
            if (normalized.manualFields() != null && Arrays.asList(normalized.manualFields()).contains("language")
                    && normalized.language() != null) {
                terms.ensureLanguages(normalized.language());
            }
            if (knowledgeTerms != null) terms.saveBookKnowledgeTerms(bookId, knowledgeTerms, principal);
        } else if (knowledgeTerms != null) {
            throw new IllegalStateException(messages.get("error.upload.metadata_terms_unconfigured"));
        }
        if (knowledgeDraft != null) {
            if (knowledgeDrafts == null) {
                throw new IllegalStateException(messages.get("error.upload.knowledge_draft_unconfigured"));
            }
            knowledgeDrafts.saveBook(bookId, knowledgeDraft, principal);
        }
        var saved = metadata.find(bookId).orElseThrow();
        if (skipRenameOnConflict) {
            filenames.synchronize(bookId, saved.title(), principal, true);
        } else {
            filenames.synchronize(bookId, saved.title(), principal);
        }
    }
}
