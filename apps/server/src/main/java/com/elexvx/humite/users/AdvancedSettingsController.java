package com.elexvx.humite.users;

import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
@RequestMapping("/api/v1/advanced-settings")
@PreAuthorize("isAuthenticated()")
// 管理并持久化运行时高级配置；读取与修改分别由 settings.advanced.view/edit 权限控制。
// Manages persisted runtime advanced settings; reads and writes require settings.advanced.view/edit.
public class AdvancedSettingsController {
    private final AdvancedSettingsService service;

    public AdvancedSettingsController(AdvancedSettingsService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<AdvancedSettingsService.Settings> get() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.current());
    }

    @PutMapping
    public AdvancedSettingsService.Settings save(
            Principal principal,
            @Valid @RequestBody AdvancedSettingsService.Settings settings) {
        return service.save(principal.getName(), settings);
    }
}
