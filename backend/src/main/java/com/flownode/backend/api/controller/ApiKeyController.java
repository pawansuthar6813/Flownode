package com.flownode.backend.api.controller;

import com.flownode.backend.core.auth.ApiKey;
import com.flownode.backend.core.auth.ApiKeyFilter;
import com.flownode.backend.core.auth.ApiKeyRepository;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/keys")
public class ApiKeyController {

    private final ApiKeyRepository apiKeyRepository;

    public ApiKeyController(ApiKeyRepository apiKeyRepository) {
        this.apiKeyRepository = apiKeyRepository;
    }

    @PostMapping
    public Map<String, String> generateKey(@RequestBody Map<String, String> request) {
        String name = request.getOrDefault("name", "Default Key");
        
        // Generate a new secure random key
        String rawKey = "fn_" + UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        
        ApiKey apiKey = ApiKey.builder()
                .id(UUID.randomUUID().toString())
                .name(name)
                .hashedKey(ApiKeyFilter.hashKey(rawKey))
                .createdAt(LocalDateTime.now())
                .active(true)
                .build();
                
        apiKeyRepository.save(apiKey);
        
        return Map.of(
                "message", "Keep this key safe! It will not be shown again.",
                "name", name,
                "key", rawKey
        );
    }
    
    @GetMapping
    public List<Map<String, Object>> listKeys() {
        return apiKeyRepository.findAll().stream()
                .map(key -> Map.<String, Object>of(
                        "id", key.getId(),
                        "name", key.getName(),
                        "createdAt", key.getCreatedAt() != null ? key.getCreatedAt().toString() : "",
                        "lastUsedAt", key.getLastUsedAt() != null ? key.getLastUsedAt().toString() : "",
                        "active", key.isActive()
                ))
                .collect(Collectors.toList());
    }
    
    @DeleteMapping("/{id}")
    public Map<String, String> revokeKey(@PathVariable String id) {
        apiKeyRepository.findById(id).ifPresent(key -> {
            key.setActive(false);
            apiKeyRepository.save(key);
        });
        return Map.of("message", "Key revoked successfully");
    }
}
