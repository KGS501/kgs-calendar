package com.kgs.calendar.data.remote

data class LoginFlowStart(
    val loginUrl: String,
    val pollEndpoint: String,
    val token: String,
    val enteredServerUrl: String = "",
) {
    override fun toString(): String =
        "LoginFlowStart(loginUrl=$loginUrl, pollEndpoint=$pollEndpoint, token=[REDACTED], enteredServerUrl=$enteredServerUrl)"
}

data class LoginFlowResult(
    val serverUrl: String,
    val loginName: String,
    val appPassword: String,
) {
    override fun toString(): String =
        "LoginFlowResult(serverUrl=$serverUrl, loginName=$loginName, appPassword=[REDACTED])"
}
