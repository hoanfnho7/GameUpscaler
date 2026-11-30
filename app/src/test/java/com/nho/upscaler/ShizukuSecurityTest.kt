package com.nho.upscaler

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuSecurityTest {

    @Test
    fun sanitizePackageName_acceptsValidAndroidPackages() {
        assertEquals("com.nho.upscaler", ShizukuHelper.sanitizePackageName("com.nho.upscaler"))
        assertEquals("com.miHoYo.GenshinImpact", ShizukuHelper.sanitizePackageName("  com.miHoYo.GenshinImpact  "))
        assertEquals("com.tencent.ig_2026", ShizukuHelper.sanitizePackageName("com.tencent.ig_2026"))
    }

    @Test
    fun sanitizePackageName_blocksShellInjectionPayloads() {
        val payloads = listOf(
            "",
            "   ",
            "com.game; rm -rf /data/local/tmp",
            "com.game && id",
            "com.game | cat /etc/passwd",
            "com.game\$(reboot)",
            "com.game`whoami`",
            "com.game' OR '1'='1",
            "com.game\"/evil",
            "com.game\nid",
            "a".repeat(129)
        )
        for (payload in payloads) {
            assertEquals("Expected payload to be rejected: $payload", "", ShizukuHelper.sanitizePackageName(payload))
        }
    }
}
