package com.elexvx.humite.catalog.knowledge;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/knowledge")
// 知识图谱读取与显式生成入口；生成权限与返回范围均按调用方 Principal 授权过滤。
// Endpoints for graph reads and explicit generation; both generation and returned items enforce caller Principal scope.
public class KnowledgeController {
    private final KnowledgeService service;

    public KnowledgeController(KnowledgeService service) {
        this.service = service;
    }

    @GetMapping
    public KnowledgeList list(Principal principal) {
        return new KnowledgeList(service.list(principal));
    }

    @PostMapping("/books/{bookId}/generate")
    @PreAuthorize("isAuthenticated()")
    public KnowledgeList generate(@PathVariable UUID bookId, Principal principal) {
        service.generate(bookId, principal);
        return new KnowledgeList(service.list(principal));
    }

    public record KnowledgeList(List<KnowledgeRepository.KnowledgeBook> items) {}
}
