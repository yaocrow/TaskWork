package com.taskwork.agent

/**
 * How the phone agent asks the model for its next action.
 *
 * [AUTO] is the default: use native tool calling when the provider preset advertises it and
 * fall back to the structured-JSON protocol otherwise. [NATIVE] forces tools for gateways that
 * support them but do not expose a capability flag. [JSON] keeps the proven compatibility path.
 *
 * The mode is persisted by name, so the enum names are covered by the R8 keep rules.
 */
enum class AgentToolMode {
    AUTO,
    NATIVE,
    JSON;

    fun useNativeTools(capabilitiesSupportTools: Boolean): Boolean = when (this) {
        AUTO -> capabilitiesSupportTools
        NATIVE -> true
        JSON -> false
    }

    companion object {
        fun fromName(raw: String?): AgentToolMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}