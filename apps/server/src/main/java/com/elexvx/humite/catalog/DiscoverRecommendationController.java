package com.elexvx.humite.catalog;


import jakarta.validation.Valid;
import com.elexvx.humite.catalog.DiscoverRecommendationModels.RecommendationFeed;
import com.elexvx.humite.catalog.DiscoverRecommendationModels.RecommendationShelf;
import java.security.Principal;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/discover/recommendations")
// 发现页自动整理推荐入口：按访客/登录权限返回规则归类专题或触发 AI 智能策划。
// Discover auto-organization endpoint: serves rule-organized shelves or triggers on-demand AI curation within viewer scope.
public class DiscoverRecommendationController {
    private final DiscoverRecommendationService service;

    public DiscoverRecommendationController(DiscoverRecommendationService service) {
        this.service = service;
    }

    @GetMapping
    RecommendationFeed list(Principal principal) {
        return service.recommend(principal);
    }

    @GetMapping("/{shelfId}")
    RecommendationShelf get(@PathVariable String shelfId, Principal principal) {
        return service.getShelf(shelfId, principal);
    }

    @PostMapping("/ai")
    @PreAuthorize("isAuthenticated()")
    RecommendationFeed generateAi(@Valid @RequestBody(required = false) GenerateAiRequest input, Principal principal)
            throws Exception {
        boolean consent = input != null && input.consent();
        return service.generateAi(consent, principal);
    }

    public record GenerateAiRequest(boolean consent) {
    }
}
