package com.taskwork.ai.model

/**
 * Effective provider choices for the three phone-agent roles.
 *
 * Execution is the task's decision model. Fast is used for routing and clearly simple,
 * single-step tasks. Verification is an independent completion reviewer. Missing or stale
 * role ids fall back to the default / execution provider, so a deleted provider can never
 * leave a dangling selection.
 */
data class ResolvedProviderRoles(
    val execution: ProviderConfig,
    val fast: ProviderConfig,
    val verification: ProviderConfig
)

object ProviderRoleResolver {

    fun resolve(
        configs: List<ProviderConfig>,
        executionProviderId: Long? = null,
        fastProviderId: Long? = null,
        verificationProviderId: Long? = null
    ): ResolvedProviderRoles? {
        if (configs.isEmpty()) return null
        val execution = configs.firstOrNull { it.id == executionProviderId }
            ?: configs.firstOrNull { it.isDefault }
            ?: configs.first()
        val fast = configs.firstOrNull { it.id == fastProviderId } ?: execution
        val verification = configs.firstOrNull { it.id == verificationProviderId }
            ?: execution
        return ResolvedProviderRoles(
            execution = execution,
            fast = fast,
            verification = verification
        )
    }
}
