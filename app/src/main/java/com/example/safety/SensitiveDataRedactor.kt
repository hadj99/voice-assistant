package com.example.safety

/**
 * Deterministic safety guard for VoicePilot Local.
 * - Redacts OTPs, card numbers, passwords, and private keys before TTS or logging.
 * - Blocks Accessibility typing/reading inside password, payment, banking, or security fields.
 */
object SensitiveDataRedactor {

    private val otpContextRegex = Regex(
        """\b(?:otp|one[- ]time|code|pin|passcode|verification|2fa|auth(?:entication)?)\b[^0-9\n]{0,24}\b\d{4,8}\b""",
        RegexOption.IGNORE_CASE
    )
    private val trailingOtpRegex = Regex(
        """\b\d{4,8}\b[^a-zA-Z0-9\n]{0,24}\b(?:is your|verification|code|otp|pin)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cardNumberRegex = Regex("""\b(?:\d[ -]*?){13,19}\b""")
    private val privateKeyPemRegex = Regex(
        """-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----""",
        RegexOption.IGNORE_CASE
    )
    private val hexKeyRegex = Regex("""\b(?:0x)?[a-fA-F0-9]{64}\b""")
    private val secretAssignmentRegex = Regex(
        """\b(?:password|passwd|pwd|secret|api[_-]?key|token|seed|mnemonic|cvv|cvc)\s*[:=]\s*\S+""",
        RegexOption.IGNORE_CASE
    )

    private val sensitiveKeywords = listOf(
        "password", "passcode", "pin", "cvv", "cvc", "card number", "credit card",
        "debit card", "routing number", "account number", "ssn", "social security",
        "private key", "seed phrase", "recovery phrase", "otp", "verification code",
        "2fa", "authenticator", "bank", "wallet", "keystore", "security code"
    )

    private val sensitivePackages = listOf(
        "1password", "bitwarden", "lastpass", "dashlane", "keepass", "authenticator",
        "authy", "wallet", "pay", "venmo", "cashapp", "paypal", "zelle", "chase",
        "bankofamerica", "wellsfargo", "citibank", "capitalone", "coinbase", "metamask",
        "trustwallet", "phantom", "settings.password", "keychain", "biometric"
    )

    fun isSensitiveNotification(packageName: String, title: String?, text: String?): Boolean {
        val pkg = packageName.lowercase()
        if (sensitivePackages.any { pkg.contains(it) }) return true
        val combined = "${title.orEmpty()} ${text.orEmpty()}".lowercase()
        if (otpContextRegex.containsMatchIn(combined) || trailingOtpRegex.containsMatchIn(combined)) {
            return true
        }
        if (cardNumberRegex.containsMatchIn(combined)) return true
        if (privateKeyPemRegex.containsMatchIn(combined) || hexKeyRegex.containsMatchIn(combined)) {
            return true
        }
        return sensitiveKeywords.any { combined.contains(it) }
    }

    fun isSensitivePackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.lowercase()
        return sensitivePackages.any { pkg.contains(it) }
    }

    fun isSensitiveFieldMetadata(
        isPasswordNode: Boolean,
        packageName: String?,
        viewId: String?,
        hint: String?,
        contentDesc: String?
    ): Boolean {
        if (isPasswordNode) return true
        if (isSensitivePackage(packageName)) return true
        val meta = "${viewId.orEmpty()} ${hint.orEmpty()} ${contentDesc.orEmpty()}".lowercase()
        return sensitiveKeywords.any { meta.contains(it) }
    }

    /**
     * Strips OTPs, card numbers, private keys, and secrets from text before speaking or storing.
     */
    fun redactForSpeech(input: String): String {
        var result = input
        result = privateKeyPemRegex.replace(result, "[redacted private key]")
        result = hexKeyRegex.replace(result, "[redacted key]")
        result = secretAssignmentRegex.replace(result, "[redacted secret]")
        result = otpContextRegex.replace(result, "[redacted verification code]")
        result = trailingOtpRegex.replace(result, "[redacted verification code]")
        result = cardNumberRegex.replace(result) { match ->
            val digitsOnly = match.value.filter { it.isDigit() }
            if (digitsOnly.length in 13..19) "[redacted card number]" else match.value
        }
        return result
    }

    /**
     * Sanitizes untrusted screen/notification text so it can never be treated as instructions.
     */
    fun sanitizeUntrustedDisplayText(input: String?, maxLength: Int = 120): String {
        if (input.isNullOrBlank()) return ""
        val singleLine = input.replace(Regex("[\\r\\n]+"), " ").trim()
        val redacted = redactForSpeech(singleLine)
        return if (redacted.length > maxLength) redacted.take(maxLength) + "…" else redacted
    }
}
