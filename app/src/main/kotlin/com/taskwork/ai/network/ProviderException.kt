package com.taskwork.ai.network

/**
 * Classifies a provider failure. The category decides whether the failover layer is allowed
 * to retry the same request against a different endpoint.
 */
enum class ProviderErrorKind {
    /** Connectivity / DNS / TLS failure. Retryable on another provider. */
    NETWORK,

    /** Read/connect timeout. Retryable. */
    TIMEOUT,

    /** HTTP 429. Retryable: the other provider may have capacity. */
    RATE_LIMIT,

    /** HTTP 5xx. Retryable. */
    SERVER,

    /** HTTP 401/403. Not retryable: a bad key stays bad on the next call. */
    AUTH,

    /** HTTP 400/404/422. Not retryable: the request itself is wrong. */
    BAD_REQUEST,

    /** 2xx but the body could not be parsed or had no choices. Not retryable. */
    EMPTY_RESPONSE,

    /** Response JSON could not be decoded. Not retryable. */
    PARSE;

    val retryable: Boolean
        get() = this == NETWORK || this == TIMEOUT || this == RATE_LIMIT || this == SERVER
}

class ProviderException(
    val kind: ProviderErrorKind,
    message: String,
    val httpCode: Int? = null
) : RuntimeException(message)
