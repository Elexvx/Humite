package com.elexvx.humite.ai;

import com.elexvx.humite.catalog.terms.MetadataTermKind;
import com.elexvx.humite.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/ai")
@PreAuthorize("isAuthenticated()")
// AI 平台、可用性检查、上下文助手与书籍分析建议统一入口；各端点权限由 ApiPermissionPolicy 与服务层粒度控制。
// Unified AI controller for settings, availability status, assistance, and reusable book suggestion queries.
public class AiController {
    private final AiMetadataService ai;
    private final AiSettingsService settings;
    private final AiAssistanceService assistance;
    private final AiBookClassificationService classification;
    private final AiBookKnowledgeService knowledge;

    public AiController(AiMetadataService ai, AiSettingsService settings) {
        this(ai, settings, null, null, null, false);
    }

    @Autowired
    public AiController(AiMetadataService ai, AiSettingsService settings,
                        ObjectProvider<AiAssistanceService> assistanceProvider,
                        ObjectProvider<AiBookClassificationService> classificationProvider,
                        ObjectProvider<AiBookKnowledgeService> knowledgeProvider) {
        this(ai, settings,
                assistanceProvider == null ? null : assistanceProvider.getIfAvailable(),
                classificationProvider == null ? null : classificationProvider.getIfAvailable(),
                knowledgeProvider == null ? null : knowledgeProvider.getIfAvailable(),
                false);
    }

    static AiController withServices(AiMetadataService ai, AiSettingsService settings,
                                     AiAssistanceService assistance,
                                     AiBookClassificationService classification,
                                     AiBookKnowledgeService knowledge) {
        return new AiController(ai, settings, assistance, classification, knowledge, false);
    }

    private AiController(AiMetadataService ai, AiSettingsService settings,
                         AiAssistanceService assistance,
                         AiBookClassificationService classification,
                         AiBookKnowledgeService knowledge,
                         boolean ignoredMarker) {
        this.ai = ai;
        this.settings = settings;
        this.assistance = assistance;
        this.classification = classification;
        this.knowledge = knowledge;
    }

    @GetMapping("/status")
    AiSettingsService.AiAvailabilityView status() {
        return settings.availability();
    }

    @PostMapping("/assistance")
    AiAssistanceService.Result assist(@Valid @RequestBody AssistInput input, Principal principal) throws Exception {
        if (input.source() == AiAssistanceService.SourceType.BOOK) {
            throw ApiException.localized(HttpStatus.GONE, "BOOK_AI_DISABLED", "error.ai.book_disabled");
        }
        return assistance.assist(new AiAssistanceService.Command(
                input.source(), input.id(), input.action(), input.question(), input.draft(), input.consent()), principal);
    }

    @PostMapping("/book-suggestions")
    Object suggestBook(@Valid @RequestBody BookSuggestionRequest input, Principal principal) throws Exception {
        var sourceRequest = new AiBookSourceSupport.SourceRequest(input.source(), input.id(), input.consent());
        return switch (input.type()) {
            case CLASSIFICATION -> classification.classify(sourceRequest, principal);
            case KNOWLEDGE -> knowledge.generate(sourceRequest, principal);
            case LANGUAGE -> classification.suggestTerms(MetadataTermKind.LANGUAGE, sourceRequest, principal);
            case SERIES -> classification.suggestTerms(MetadataTermKind.SERIES, sourceRequest, principal);
        };
    }

    @GetMapping("/providers")
    AiProviderList providers() { return new AiProviderList(ai.providers()); }

    @GetMapping("/settings")
    AiSettingsService.AiSettingsView settings() { return settings.view(); }

    @PostMapping("/test")
    ConnectionResult test() throws Exception {
        long start = System.nanoTime();
        var result = ai.generateStructured("只返回 JSON：{\"text\":\"connected\"}", java.util.Map.of("task", "connection test; no user content"));
        if (!"connected".equals(result.value().path("text").asString()))
            throw ApiException.localizedBadRequest("AI_RESULT_INVALID", "error.ai.test_result_invalid");
        return new ConnectionResult(result.provider(), result.model(), (System.nanoTime() - start) / 1_000_000);
    }

    public record ConnectionResult(String provider, String model, long elapsedMs) {}

    @PostMapping("/models")
    AiMetadataService.ModelListResult models(@Valid @RequestBody FetchModelsRequest input) {
        return ai.listModels(new AiMetadataService.FetchModelsInput(
                input.id(), input.type(), input.baseUrl(), input.apiKey()));
    }

    public record FetchModelsRequest(
            @NotBlank @Size(max = 80) String id,
            @NotBlank @Size(max = 32) String type,
            @Size(max = 500) String baseUrl,
            @Size(max = 500) String apiKey) {}

    @PutMapping("/settings")
    AiSettingsService.AiSettingsView update(@Valid @RequestBody UpdateAiSettingsRequest input, Principal principal) {
        return settings.update(new AiSettingsService.AiSettingsInput(input.enabled(), input.autoMatch(), input.maxCandidates(),
                input.timeoutSeconds(), input.providers().stream().map(provider -> new AiSettingsService.AiProviderInput(
                        provider.id(), provider.label(), provider.type(), provider.enabled(), provider.baseUrl(), provider.model(),
                        provider.apiKey(), provider.clearApiKey())).toList()), principal.getName());
    }

    public record UpdateAiSettingsRequest(
            @NotNull Boolean enabled,
            @NotNull Boolean autoMatch,
            @NotNull @Min(1) @Max(10) Integer maxCandidates,
            @NotNull @Min(5) @Max(120) Integer timeoutSeconds,
            @NotNull @Size(max = 20) List<@Valid ProviderRequest> providers) {}

    public record ProviderRequest(
            @NotBlank @Size(max = 80) String id,
            @NotBlank @Size(max = 120) String label,
            @NotBlank @Size(max = 32) String type,
            boolean enabled,
            @Size(max = 500) String baseUrl,
            @Size(max = 200) String model,
            @Size(max = 500) String apiKey,
            boolean clearApiKey) {}

    public enum BookSuggestionType { CLASSIFICATION, KNOWLEDGE, LANGUAGE, SERIES }

    public record AssistInput(@NotNull AiAssistanceService.SourceType source, @Size(max = 36) String id,
                              @NotNull AiAssistanceService.Action action, @Size(max = 1000) String question,
                              @Size(max = 20000) String draft, boolean consent) {}

    public record BookSuggestionRequest(@NotNull BookSuggestionType type,
                                        @NotNull AiBookClassificationService.Source source,
                                        @NotNull UUID id,
                                        boolean consent) {}

    public record AiProviderList(List<AiMetadataService.ProviderInfo> items) {}
}
