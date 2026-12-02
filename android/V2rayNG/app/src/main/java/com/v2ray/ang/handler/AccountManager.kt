package com.v2ray.ang.handler

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * v2pher: the account this copy of the app is used with, as the desktop app has it (ServiceLib/Manager/
 * AccountManager.cs). The app is only usable signed in, with an account the service's operator made or approved, and
 * on a version the service still allows. Signed in, the app receives the servers meant for that user.
 *
 * What the service last said is stored and holds while it cannot be reached, so that a signed-in user is not locked
 * out by a bad connection; it is asked again when the app opens and every twenty minutes or so.
 */
object AccountManager {
    enum class State {
        /** Nobody is signed in: the app shows its sign-in screen and does nothing else. */
        SIGNED_OUT,
        SIGNED_IN,

        /** This version is older than the service allows: only the update screen is shown. */
        UPDATE_REQUIRED,
    }

    /** What the service answered: its HTTP status and the JSON object it sent; status 0 when it could not be reached. */
    class Answer(val status: Int, val json: JsonObject?)

    const val PLATFORM = "Android"

    private const val PREF_TOKEN = "pref_v2pher_account_token"
    private const val PREF_USER = "pref_v2pher_account_user"
    private const val PREF_REQUIRED_VERSION = "pref_v2pher_required_version"
    private const val PREF_DOWNLOAD_URL = "pref_v2pher_download_url"
    private const val PREF_MESSAGE = "pref_v2pher_account_message"
    private const val PREF_SIGNUP_CLOSED = "pref_v2pher_signup_closed"

    private const val DEFAULT_DOWNLOAD = "https://github.com/edwin3arki3/v2phxr/releases/latest"
    private const val CHECK_TASK_NAME = "v2pher_account_check"
    private const val CHECK_INTERVAL_MINUTES = 20L
    private const val TIMEOUT_SECONDS = 20L
    private const val FEED_MARKER = "#v2pher-feed:"
    private const val UNREACHABLE = "The service cannot be reached. Check your connection and try again."

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changes = MutableStateFlow(0)

    /** Counts up whenever what is stored about the account changed in this process; the screens read it again then. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    // ------------------------------------------------------------------ what is known

    /** The version sent to the service: the numbers of the version name only, as "0.1.0". */
    val appVersion: String get() = versionNumbers(BuildConfig.VERSION_NAME)

    fun state(): State = stateOf(token(), requiredVersion(), appVersion)

    fun allowed(): Boolean = state() == State.SIGNED_IN

    fun username(): String = read(PREF_USER)

    /** What to tell the user on the sign-in screen: why they are there. */
    fun message(): String = read(PREF_MESSAGE)

    fun signupOpen(): Boolean = !MmkvManager.decodeSettingsBool(PREF_SIGNUP_CLOSED, false)

    fun requiredVersion(): String = read(PREF_REQUIRED_VERSION)

    /** Where the update screen sends the user: what the service named, if that is an https address. */
    fun downloadUrl(): String = read(PREF_DOWNLOAD_URL).takeIf { it.startsWith("https://") } ?: DEFAULT_DOWNLOAD

    internal fun token(): String = read(PREF_TOKEN)

    private fun read(key: String): String = MmkvManager.decodeSettingsString(key, "") ?: ""

    /** The screens of this process look at the stored account again, as when the app comes to the front. */
    fun noteChanged() {
        changes.value = changes.value + 1
    }

    // ------------------------------------------------------------------ rules, without storage

    /** The numbers of a version name: "0.1.0" of "0.1.0-beta", "0" when it has none. */
    fun versionNumbers(name: String?): String = Regex("\\d+(\\.\\d+)*").find(name.orEmpty())?.value ?: "0"

    /** Whether version [mine] is older than [required]; never when the service required none, or one that is no version. */
    fun isTooOld(required: String?, mine: String?): Boolean {
        val needed = required?.trim().orEmpty()
        if (!Regex("\\d+(\\.\\d+)*").matches(needed)) return false
        val a = needed.split('.').map { it.toLongOrNull() ?: 0L }
        val b = versionNumbers(mine).split('.').map { it.toLongOrNull() ?: 0L }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0L }
            val y = b.getOrElse(i) { 0L }
            if (x != y) return y < x
        }
        return false
    }

    fun stateOf(token: String?, required: String?, mine: String?): State = when {
        isTooOld(required, mine) -> State.UPDATE_REQUIRED
        token.isNullOrEmpty() -> State.SIGNED_OUT
        else -> State.SIGNED_IN
    }

    /**
     * What [text], answered with [status], says as the service: its JSON object. Null when it is not the service
     * answering: an error of something in between, or anything that is no JSON object, such as a CDN's error page.
     */
    fun readAnswer(status: Int, text: String?): Answer? {
        if (status >= 500 || text.isNullOrBlank()) return null
        return try {
            val parsed = JsonParser.parseString(text)
            if (parsed.isJsonObject) Answer(status, parsed.asJsonObject) else null
        } catch (e: Exception) {
            null
        }
    }

    /** Whether [text] is a feed of the service: it starts with the service's mark. */
    fun isFeedText(text: String?): Boolean = text?.trimStart('﻿', ' ', '\r', '\n')?.startsWith(FEED_MARKER) == true

    /** The text of the member [name] of [json], "" when it has none. */
    fun textOf(json: JsonObject?, name: String): String = try {
        json?.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    } catch (e: Exception) {
        ""
    }

    /** Whether [username] and [password] are ones the service takes; else what to tell the user. */
    fun problemWith(username: String, password: String): String? = when {
        !Regex("^[A-Za-z0-9._-]{3,32}$").matches(username.trim()) ->
            "A username is 3 to 32 letters, digits, dots, dashes or underscores."
        password.length < 8 -> "A password is at least 8 characters."
        else -> null
    }

    // ------------------------------------------------------------------ asking the service

    /** Asks the service whether this account and this version may still be used. */
    fun check() {
        val token = token()
        val answer = send(if (token.isEmpty()) "version" else "me", null, token, post = false)
        if (answer.status == 0) return
        readVersion(answer.json)
        if (isTooOld(requiredVersion(), appVersion)) {
            stopConnection()
            noteChanged()
            return
        }
        if (token.isEmpty()) {
            noteChanged()
            return
        }
        if (answer.status == 200) {
            if (message().isNotEmpty()) MmkvManager.encodeSettings(PREF_MESSAGE, "")
            noteChanged()
            return
        }
        if (answer.status == 401 || answer.status == 403) {
            drop(if (answer.status == 403) "This account has been blocked." else "You have been signed out. Sign in again.")
            // Whether this version is still allowed is asked without the account now
            val version = send("version", null, "", post = false)
            if (version.status == 200) {
                readVersion(version.json)
                noteChanged()
            }
        }
    }

    /** [check], off the caller's thread. */
    fun checkInBackground() {
        scope.launch {
            try {
                check()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Account: check", e)
            }
        }
    }

    /** Signs in. Null when it worked, otherwise what to tell the user. */
    fun signIn(username: String, password: String): String? {
        val body = JsonObject().apply {
            addProperty("username", username.trim())
            addProperty("password", password)
        }
        val answer = send("login", body, "", post = true)
        if (answer.status == 0) return UNREACHABLE
        val token = textOf(answer.json, "token")
        if (answer.status != 200 || token.isEmpty()) {
            return textOf(answer.json, "message").ifEmpty { "Signing in did not work. Try again." }
        }
        MmkvManager.encodeSettings(PREF_TOKEN, token)
        MmkvManager.encodeSettings(PREF_USER, textOf(answer.json, "username").ifEmpty { username.trim() })
        MmkvManager.encodeSettings(PREF_MESSAGE, "")
        readVersion(answer.json)
        if (!isTooOld(requiredVersion(), appVersion)) {
            try {
                BuiltinFeed.ensure()
                BuiltinFeed.update()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Account: the servers after signing in", e)
            }
        }
        scheduleChecks()
        noteChanged()
        return null
    }

    /** Asks the operator for an account. Whether it worked, and what to tell the user. */
    fun requestAccess(username: String, password: String): Pair<Boolean, String> {
        val body = JsonObject().apply {
            addProperty("username", username.trim())
            addProperty("password", password)
        }
        val answer = send("signup", body, "", post = true)
        return when (answer.status) {
            0 -> false to UNREACHABLE
            200 -> true to "Your request was sent. You can sign in with this username and password once it is approved."
            else -> false to textOf(answer.json, "message").ifEmpty { "The request could not be sent. Try again." }
        }
    }

    /** [signOut], off the caller's thread. */
    fun signOutInBackground() {
        scope.launch {
            try {
                signOut()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Account: sign out", e)
            }
        }
    }

    fun signOut() {
        val token = token()
        if (token.isNotEmpty()) send("logout", JsonObject(), token, post = true)
        drop("")
    }

    /**
     * The text of this user's feed, with the status the service answered: 200 with the text, 401 or 403 with none
     * when the account is no longer taken, 0 with none when the service could not be reached.
     */
    fun fetchFeed(): Pair<Int, String?> {
        val token = token()
        if (token.isEmpty()) return 401 to null
        for (base in BuiltinFeed.BASES) {
            for (client in clients()) {
                try {
                    client.newCall(request("$base/api/feed", token).build()).execute().use { response ->
                        val text = response.body.string()
                        if (response.code == 200 && isFeedText(text)) return 200 to text
                        if ((response.code == 401 || response.code == 403) && readAnswer(response.code, text) != null) {
                            return response.code to null
                        }
                    }
                } catch (e: Exception) {
                    LogUtil.w(AppConfig.TAG, "Account feed: ${e.message}")
                }
            }
        }
        return 0 to null
    }

    /** Sends [body] to the service as "stats"; the status it answered, 0 when it could not be reached. */
    fun sendStats(body: JsonObject): Int = send("stats", body, token(), post = true).status

    // ------------------------------------------------------------------ the regular check

    /** The account is asked about every twenty minutes or so, whether the app is open or not. */
    fun scheduleChecks(context: Context = AngApplication.application) {
        try {
            val request = PeriodicWorkRequestBuilder<CheckTask>(CHECK_INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(CHECK_INTERVAL_MINUTES, TimeUnit.MINUTES)
                .build()
            RemoteWorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(CHECK_TASK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Account: scheduling its check", e)
        }
    }

    class CheckTask(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            try {
                check()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Account: regular check", e)
            }
            return Result.success()
        }
    }

    // ------------------------------------------------------------------ inside

    /** The account is gone from this copy: its key, its servers, and the connection. */
    private fun drop(message: String) {
        MmkvManager.encodeSettings(PREF_TOKEN, "")
        MmkvManager.encodeSettings(PREF_MESSAGE, message)
        stopConnection()
        try {
            if (MmkvManager.tryClearSubscriptionServers(BuiltinFeed.SUB_ID)) SettingsChangeManager.makeSetupGroupTab()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Account: removing its servers", e)
        }
        noteChanged()
    }

    private fun stopConnection() {
        try {
            LauncherManager.stopService(AngApplication.application)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Account: stopping the connection", e)
        }
    }

    private fun readVersion(json: JsonObject?) {
        if (json == null || !json.has("required_version")) return
        MmkvManager.encodeSettings(PREF_REQUIRED_VERSION, textOf(json, "required_version"))
        MmkvManager.encodeSettings(PREF_DOWNLOAD_URL, textOf(json, "download_url"))
        val signup = json.get("signup_open")
        val open = try {
            signup == null || !signup.isJsonPrimitive || signup.asBoolean
        } catch (e: Exception) {
            true
        }
        MmkvManager.encodeSettings(PREF_SIGNUP_CLOSED, !open)
    }

    private fun request(url: String, token: String): Request.Builder {
        val builder = Request.Builder().url(url)
            .header("X-V2pher-Version", appVersion)
            .header("X-V2pher-Platform", PLATFORM)
        if (token.isNotEmpty()) builder.header("Authorization", "Bearer $token")
        return builder
    }

    /** The ways out, in the order they are tried: through the VPN's own HTTP port, then directly. */
    private fun clients(): List<OkHttpClient> {
        fun base() = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val direct = base().build()
        val port = try {
            SettingsManager.getHttpPort()
        } catch (e: Exception) {
            0
        }
        if (port <= 0) return listOf(direct)
        val proxied = base().proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
        val user = SettingsManager.getSocksUsername()
        val pass = SettingsManager.getSocksPassword()
        if (!user.isNullOrBlank() && !pass.isNullOrBlank()) {
            proxied.proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) {
                    null
                } else {
                    response.request.newBuilder().header("Proxy-Authorization", Credentials.basic(user, pass)).build()
                }
            }
        }
        return listOf(proxied.build(), direct)
    }

    /**
     * Asks the service, at each of its addresses in turn, through the VPN and directly. Status 0 when none of them
     * answered as the service does; an error page of something in between is not an answer.
     */
    private fun send(route: String, body: JsonObject?, token: String, post: Boolean): Answer {
        val json = "application/json; charset=utf-8".toMediaType()
        for (base in BuiltinFeed.BASES) {
            for (client in clients()) {
                try {
                    val builder = request("$base/api/$route", token)
                    if (post) builder.post((body ?: JsonObject()).toString().toRequestBody(json))
                    client.newCall(builder.build()).execute().use { response ->
                        readAnswer(response.code, response.body.string())?.let { return it }
                    }
                } catch (e: Exception) {
                    LogUtil.w(AppConfig.TAG, "Account $route: ${e.message}")
                }
            }
        }
        return Answer(0, null)
    }
}
