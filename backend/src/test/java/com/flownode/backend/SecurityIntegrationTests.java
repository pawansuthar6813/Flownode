package com.flownode.backend;

import com.flownode.backend.core.auth.ApiKeyFilter;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class SecurityIntegrationTests {

    @Test
    public void testApiKeyHashing() {
        String rawKey = "fn_test_key_123";
        String hashedKey = ApiKeyFilter.hashKey(rawKey);
        
        assertNotNull(hashedKey);
        // Hashing the same key twice should produce the same result (deterministic)
        String hashedKey2 = ApiKeyFilter.hashKey(rawKey);
        assertEquals(hashedKey, hashedKey2, "Hashes of the same key should match");
        
        // Let's verify standard SHA-256 base64 length (approx 44 chars)
        assertEquals(44, hashedKey.length(), "SHA-256 base64 should be 44 chars long");
    }
}
