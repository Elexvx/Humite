package com.elexvx.humite.ai;

import com.elexvx.humite.catalog.knowledge.KnowledgeDraft;
import com.elexvx.humite.catalog.terms.MetadataTermKind;
import com.elexvx.humite.common.ApiException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookAiRemovalTest {
    @Test void rejectsLegacyBookRequestsBeforeCallingTheService() {
        var service = mock(AiAssistanceService.class);
        var controller = AiController.withServices(null, null, service, null, null);
        var input = new AiController.AssistInput(AiAssistanceService.SourceType.BOOK, null,
                AiAssistanceService.Action.SUMMARY, null, null, true);
        assertThatThrownBy(() -> controller.assist(input, () -> "reader"))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code()).isEqualTo("BOOK_AI_DISABLED"));
        verifyNoInteractions(service);
    }

    @Test void bookSuggestionsEndpointDispatchesAllModesThroughSharedController() throws Exception {
        var classification = mock(AiBookClassificationService.class);
        var knowledge = mock(AiBookKnowledgeService.class);
        var controller = AiController.withServices(null, null, null, classification, knowledge);
        UUID id = UUID.randomUUID();
        var principal = (java.security.Principal) () -> "reader";
        var sourceReq = new AiBookSourceSupport.SourceRequest(AiBookClassificationService.Source.BOOK, id, true);

        var classResult = new AiBookClassificationService.Result(List.of(), List.of("生态"), List.of(), 1, 2, "1/2");
        when(classification.classify(sourceReq, principal)).thenReturn(classResult);
        var draft = new KnowledgeDraft(List.of(), "sha256:x", 1, 2, "p1");
        when(knowledge.generate(sourceReq, principal)).thenReturn(draft);
        var terms = new AiBookClassificationService.TermSuggestions(List.of(new AiBookClassificationService.TermValue("zh", "中文")));
        when(classification.suggestTerms(MetadataTermKind.LANGUAGE, sourceReq, principal)).thenReturn(terms);
        when(classification.suggestTerms(MetadataTermKind.SERIES, sourceReq, principal)).thenReturn(terms);

        assertThat(controller.suggestBook(new AiController.BookSuggestionRequest(
                AiController.BookSuggestionType.CLASSIFICATION, AiBookClassificationService.Source.BOOK, id, true), principal))
                .isSameAs(classResult);
        assertThat(controller.suggestBook(new AiController.BookSuggestionRequest(
                AiController.BookSuggestionType.KNOWLEDGE, AiBookClassificationService.Source.BOOK, id, true), principal))
                .isSameAs(draft);
        assertThat(controller.suggestBook(new AiController.BookSuggestionRequest(
                AiController.BookSuggestionType.LANGUAGE, AiBookClassificationService.Source.BOOK, id, true), principal))
                .isSameAs(terms);
        assertThat(controller.suggestBook(new AiController.BookSuggestionRequest(
                AiController.BookSuggestionType.SERIES, AiBookClassificationService.Source.BOOK, id, true), principal))
                .isSameAs(terms);
    }
}
