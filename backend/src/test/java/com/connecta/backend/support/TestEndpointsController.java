package com.connecta.backend.support;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TestEndpointsController {
    @GetMapping("/api/test/protected")
    public String protectedEndpoint() {
        return "ok";
    }

    @GetMapping("/api/admin/test")
    public String adminByUrlRule() {
        return "admin";
    }

    @GetMapping("/api/test/admin-only")
    @PreAuthorize("hasRole('ADMIN')")
    public String adminByAnnotation() {
        return "admin";
    }

    @GetMapping("/api/test/agent-and-above")
    @PreAuthorize("hasRole('AGENT')")
    public String agentAndAbove() {
        return "agent";
    }
}
