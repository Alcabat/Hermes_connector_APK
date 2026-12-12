package com.alcabat.hermesconnector.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Erreur exploitable par l'UI (jamais de corps de réponse sensible). */
class HermesWebException(message: String, val code: Int? = null, val reason: String? = null) : Exception(message)

/** Notification `event` de la gateway. */
data class GatewayEvent(
    val type: String,
    val sessionId: String?,
    val payload: JsonObject,
    val seq: Long?,
    val executionGeneration: Long?,
)

/** Requête serveur→client (contrat legacy : `approval`, `clarify`, …). */
data class ServerRequest(val id: String, val method: String, val params: JsonObject, val replayed: Boolean)

sealed interface WebState {
    data object Disconnected : WebState
    data object Connecting : WebState
    /** @property canonical contrat `hermes-gateway-v1` (gateway.ready.session_authority = true). */
    data class Connected(val canonical: Boolean) : WebState
    data class Failed(val message: String) : WebState
}

/** CookieJar en mémoire, propre à UNE connexion (jamais partagé entre profils). */
class MemoryCookieJar : CookieJar {
    private val cookies = ConcurrentHashMap<String, Cookie>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { c -> this.cookies["${c.domain}|${c.path}|${c.name}"] = c }
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.entries.removeIf { it.value.expiresAt < now }
        return cookies.values.filter { it.matches(url) }
    }
    fun clear() = cookies.clear()
}

/**
 * Transport du serveur web Hermes (dashboard / `hermes serve`) :
 * login cookie → ticket WebSocket à usage unique → JSON-RPC 2.0 sur `/api/ws`.
 *
 * Calqué sur `apps/shared/src/json-rpc-channel.ts` : corrélation par id, notifications `event`,
 * requêtes serveur→client, heartbeat `gateway.ping`, frames multiples séparées par des sauts de ligne.
 */
class HermesWebClient(
    baseUrl: String,
    private val username: String,
    private val password: String,
    /** Profil passant par WireGuard / Tailscale (trafic déjà chiffré par le tunnel). */
    tunneled: Boolean = false,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val base: HttpUrl = normalizeBase(baseUrl)
    /** Origine envoyée dans l'en-tête Origin (contrôles CSRF/Origin du serveur). */
    val origin: String = base.scheme + "://" + base.host + (if (base.port != HttpUrl.defaultPort(base.scheme)) ":${base.port}" else "")
    private val cookieJar = MemoryCookieJar()
    // Pool de connexions et threads partagés entre agents ; cookies (session) propres à chaque connexion.
    private val http = sharedHttp.newBuilder().cookieJar(cookieJar)
        .addNetworkInterceptor(TransportGuard(base, tunneled))
        .let(TrustStore::applyTo).build()

    private val _state = MutableStateFlow<WebState>(WebState.Disconnected)
    val state: StateFlow<WebState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 1024)
    val events: SharedFlow<GatewayEvent> = _events.asSharedFlow()

    private val _serverRequests = MutableSharedFlow<ServerRequest>(extraBufferCapacity = 64)
    val serverRequests: SharedFlow<ServerRequest> = _serverRequests.asSharedFlow()

    private val connectMutex = Mutex()
    private var socket: WebSocket? = null
    private var generation = 0L
    /**
     * Numéro de la connexion WebSocket courante. Une session ouverte (resume/create) appartient à la
     * connexion qui l'a ouverte : après une reconnexion, il faut la rouvrir avant d'y écrire.
     */
    val connectionGeneration: Long get() = generation
    private val nextId = AtomicLong(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonElement>>()
    private val answered = ConcurrentHashMap.newKeySet<String>()
    private var heartbeatJob: Job? = null
    @Volatile private var lastInbound = 0L
    private var loggedIn = false

    val isCanonical: Boolean get() = (state.value as? WebState.Connected)?.canonical == true

    // ------------------------------------------------------------------ REST / authentification

    private fun url(path: String): HttpUrl = base.newBuilder().addPathSegments(path.trimStart('/')).build()

    private fun get(path: String) = Request.Builder().url(url(path)).header("Origin", origin).header("Accept", "application/json").get().build()

    private fun post(path: String, body: JsonObject) = Request.Builder().url(url(path))
        .header("Origin", origin).header("Accept", "application/json")
        .post(body.toString().toRequestBody("application/json".toMediaType())).build()

    private fun Response.jsonBody(): JsonObject? = runCatching { json.parseToJsonElement(body?.string().orEmpty()).jsonObject }.getOrNull()

    /** Disponibilité + `auth_required` (GET /api/status). */
    suspend fun status(): JsonObject = withContext(Dispatchers.IO) {
        try {
            http.newCall(get("/api/status")).execute().use { r ->
                if (r.code == 404) throw HermesWebException("Aucun serveur web Hermes à cette adresse (/api/status introuvable).", 404)
                if (!r.isSuccessful) throw HermesWebException("Serveur indisponible (HTTP ${r.code}).", r.code)
                r.jsonBody() ?: throw HermesWebException("Réponse /api/status illisible.")
            }
        } catch (e: IOException) {
            throw HermesWebException("Serveur injoignable — " + NetErrors.describe(e))
        }
    }

    /** Connexion par mot de passe (fournisseur `basic`) puis vérification de session. */
    suspend fun login() = withContext(Dispatchers.IO) {
        val st = status()
        val required = (st["auth_required"] as? JsonPrimitive)?.booleanOrNull ?: true
        if (!required) { loggedIn = true; return@withContext }
        if (username.isBlank() || password.isEmpty()) throw HermesWebException("Identifiant et mot de passe Hermes requis.")
        try {
            val body = buildJsonObject { put("provider", "basic"); put("username", username); put("password", password) }
            http.newCall(post("/auth/password-login", body)).execute().use { r ->
                when (r.code) {
                    401 -> throw HermesWebException("Identifiant ou mot de passe Hermes incorrect.", 401)
                    404 -> throw HermesWebException("Connexion par mot de passe non activée sur ce serveur (fournisseur « basic » inconnu).", 404)
                    429 -> throw HermesWebException("Trop de tentatives : réessayez plus tard.", 429)
                    503 -> throw HermesWebException("Fournisseur d'authentification indisponible.", 503)
                }
                if (!r.isSuccessful) throw HermesWebException("Échec de connexion (HTTP ${r.code}).", r.code)
                val ok = (r.jsonBody()?.get("ok") as? JsonPrimitive)?.booleanOrNull
                if (ok == false) throw HermesWebException("Connexion refusée par le serveur.")
            }
            http.newCall(get("/api/auth/me")).execute().use { r ->
                if (!r.isSuccessful) throw HermesWebException("Session non établie après connexion (HTTP ${r.code}). Vérifiez l'URL (Origine/Host) et HTTPS.", r.code)
            }
            loggedIn = true
        } catch (e: IOException) {
            throw HermesWebException("Erreur réseau — " + NetErrors.describe(e))
        }
    }

    /**
     * Télécharge un fichier produit par l'agent (chemin serveur) avec la session de connexion.
     * Essaie les routes du dashboard dans l'ordre : `/api/fs/download`, `/api/files/download`,
     * puis `/api/files/read` (JSON `data_url`). Les fichiers sensibles sont refusés par le serveur.
     * @return (type MIME, octets)
     */
    suspend fun download(path: String, sessionId: String?, maxBytes: Long = MAX_DOWNLOAD_BYTES): Pair<String, ByteArray> = withContext(Dispatchers.IO) {
        if (!loggedIn) login()
        var lastError: HermesWebException? = null
        for (route in listOf("api/fs/download", "api/files/download", "api/files/read")) {
            val result = try {
                fetchFile(route, path, sessionId, maxBytes) ?: run {
                    // 401 : session expirée → reconnexion puis un seul nouvel essai
                    loggedIn = false
                    login()
                    fetchFile(route, path, sessionId, maxBytes)
                }
            } catch (e: IOException) {
                throw HermesWebException("Erreur réseau — " + NetErrors.describe(e))
            }
            when (result) {
                is FileFetch.Ok -> return@withContext result.mime to result.bytes
                is FileFetch.Fatal -> throw result.error
                is FileFetch.Next -> lastError = result.error
                null -> lastError = HermesWebException("Session refusée pour le téléchargement.", 401)
            }
        }
        throw lastError ?: HermesWebException("Téléchargement impossible : $path")
    }

    /**
     * GET JSON authentifié (cookie de session) sur une route REST du dashboard, ex. `api/profiles`.
     * Reconnexion automatique une fois si la session a expiré. Retourne null si la route n'existe pas (404).
     */
    suspend fun getJson(path: String, query: Map<String, String> = emptyMap()): JsonObject? = restJson(path, query, null)

    /** GET authentifié dont la réponse peut être une liste JSON (null si 404). */
    suspend fun getJsonAny(path: String, query: Map<String, String> = emptyMap()): JsonElement? = restAny(path, query, null, null, "GET")

    /** PUT JSON authentifié (null si la route n'existe pas : 404). */
    suspend fun putJson(path: String, body: JsonObject, query: Map<String, String> = emptyMap()): JsonObject? =
        restJson(path, query, body, method = "PUT")

    /** POST JSON authentifié sur le dashboard (null si la route n'existe pas : 404). */
    suspend fun postJson(path: String, body: JsonObject, query: Map<String, String> = emptyMap(), timeoutMs: Long = 30_000): JsonObject? =
        restJson(path, query, body, timeoutMs)

    private suspend fun restJson(path: String, query: Map<String, String>, post: JsonObject?, timeoutMs: Long? = null, method: String = "POST"): JsonObject? =
        restAny(path, query, post, timeoutMs, if (post == null) "GET" else method)?.let {
            it as? JsonObject ?: throw HermesWebException("Réponse illisible ($path).")
        }

    private suspend fun restAny(path: String, query: Map<String, String>, body: JsonObject?, timeoutMs: Long?, method: String): JsonElement? = withContext(Dispatchers.IO) {
        if (!loggedIn) login()
        val u = base.newBuilder().addPathSegments(path.trimStart('/')).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val client = if (timeoutMs != null) http.newBuilder().readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS).build() else http
        fun call(): Triple<Int, JsonElement?, String?> {
            val b = Request.Builder().url(u).header("Origin", origin).header("Accept", "application/json")
            if (body != null) b.method(method, body.toString().toRequestBody("application/json".toMediaType())) else b.get()
            return client.newCall(b.build()).execute().use { r ->
                val e = runCatching { json.parseToJsonElement(r.body?.string().orEmpty()) }.getOrNull()
                Triple(r.code, if (r.isSuccessful) e else null, ((e as? JsonObject)?.get("detail") as? JsonPrimitive)?.contentOrNull)
            }
        }
        try {
            var (code, res, detail) = call()
            if (code == 401) { loggedIn = false; login(); call().also { code = it.first; res = it.second; detail = it.third } }
            when {
                code == 404 -> null
                code == 403 -> throw HermesWebException("Accès refusé par le serveur ($path).", 403)
                code !in 200..299 -> throw HermesWebException(detail?.take(200) ?: "Erreur serveur sur $path (HTTP $code).", code)
                else -> res ?: throw HermesWebException("Réponse illisible ($path).")
            }
        } catch (e: IOException) {
            throw HermesWebException("Erreur réseau — " + NetErrors.describe(e))
        }
    }

    private sealed interface FileFetch {
        class Ok(val mime: String, val bytes: ByteArray) : FileFetch
        class Next(val error: HermesWebException) : FileFetch
        class Fatal(val error: HermesWebException) : FileFetch
    }

    /** Un essai sur une route ; null si HTTP 401. */
    private fun fetchFile(route: String, path: String, sessionId: String?, maxBytes: Long): FileFetch? {
        val u = base.newBuilder().addPathSegments(route).addQueryParameter("path", path)
            .apply { if (sessionId != null && route.startsWith("api/fs")) addQueryParameter("session_id", sessionId) }.build()
        http.newCall(Request.Builder().url(u).header("Origin", origin).get().build()).execute().use { r ->
            when (r.code) {
                401 -> return null
                403 -> return FileFetch.Fatal(HermesWebException("Accès refusé à ce fichier par le serveur (fichier sensible ou hors des dossiers autorisés).", 403))
                413 -> return FileFetch.Fatal(HermesWebException("Fichier trop volumineux pour être téléchargé.", 413))
                404 -> return FileFetch.Next(HermesWebException("Fichier introuvable sur le serveur : $path", 404))
            }
            if (!r.isSuccessful) return FileFetch.Next(HermesWebException("Téléchargement refusé (HTTP ${r.code}).", r.code))
            val body = r.body ?: return FileFetch.Next(HermesWebException("Réponse vide"))
            if (body.contentLength() > maxBytes) {
                return FileFetch.Fatal(HermesWebException("Fichier trop volumineux (${body.contentLength() / 1024 / 1024} Mo)."))
            }
            val type = body.contentType()?.let { "${it.type}/${it.subtype}" }.orEmpty()
            // Taille non annoncée (envoi par morceaux) : lecture plafonnée, jamais au-delà de la limite.
            val src = body.source()
            if (src.request(maxBytes + 1)) return FileFetch.Fatal(HermesWebException("Fichier trop volumineux (plus de ${maxBytes / 1024 / 1024} Mo)."))
            val bytes = src.buffer.readByteArray()
            val looksJson = type == "application/json" && !path.endsWith(".json", ignoreCase = true)
            if (route == "api/files/read" || looksJson) {
                val o = runCatching { json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject }.getOrNull()
                val dataUrl = (o?.get("data_url") ?: o?.get("dataUrl")) as? JsonPrimitive
                val du = dataUrl?.contentOrNull
                if (du != null && du.startsWith("data:") && ',' in du) {
                    val comma = du.indexOf(',')
                    val mime = du.substring(5, comma).substringBefore(';').ifBlank { "application/octet-stream" }
                    return FileFetch.Ok(mime, java.util.Base64.getMimeDecoder().decode(du.substring(comma + 1)))
                }
                if (route == "api/files/read") return FileFetch.Next(HermesWebException("Réponse inattendue du serveur pour $path"))
            }
            return FileFetch.Ok(type.ifBlank { "application/octet-stream" }, bytes)
        }
    }

    /** Ticket WebSocket à usage unique (≈30 s). Null si le serveur n'exige pas d'authentification et n'en délivre pas. */
    private suspend fun wsTicket(): String? = withContext(Dispatchers.IO) {
        http.newCall(post("/api/auth/ws-ticket", JsonObject(emptyMap()))).execute().use { r ->
            if (r.code == 401 || r.code == 403) {
                loggedIn = false
                throw HermesWebException("Session expirée.", r.code)
            }
            if (r.code == 404) return@withContext null
            if (!r.isSuccessful) throw HermesWebException("Ticket WebSocket refusé (HTTP ${r.code}).", r.code)
            (r.jsonBody()?.get("ticket") as? JsonPrimitive)?.contentOrNull
        }
    }

    // ------------------------------------------------------------------ WebSocket

    /** Garantit une connexion ouverte (login + nouveau ticket à chaque ouverture). */
    suspend fun ensureConnected() = connectMutex.withLock {
        if (state.value is WebState.Connected && socket != null) return@withLock
        lastDisconnect = null
        _state.value = WebState.Connecting
        try {
            if (!loggedIn) login()
            val ticket = try {
                wsTicket()
            } catch (e: HermesWebException) {
                if (e.code == 401 || e.code == 403) { login(); wsTicket() } else throw e
            }
            open(ticket)
        } catch (e: HermesWebException) {
            _state.value = WebState.Failed(e.message ?: "Erreur")
            throw e
        } catch (e: IOException) {
            val msg = "Erreur réseau — " + NetErrors.describe(e)
            _state.value = WebState.Failed(msg)
            throw HermesWebException(msg)
        }
    }

    private suspend fun open(ticket: String?) {
        val wsBase = base.newBuilder().addPathSegments("api/ws").apply { if (ticket != null) addQueryParameter("ticket", ticket) }.build()
        val wsUrl = wsBase.toString().replaceFirst(Regex("^http"), "ws")
        val opened = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Boolean>()
        val gen = ++generation
        val request = Request.Builder().url(wsUrl).header("Origin", origin).build()
        val ws = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { opened.complete(Unit) }
            override fun onMessage(webSocket: WebSocket, text: String) { if (gen == generation) onText(text, ready) }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { if (gen == generation) onText(bytes.utf8(), ready) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val why = if (reason.isNotBlank()) " : ${reason.take(200)}" else ""
                val msg = when (code) {
                    4401 -> "WebSocket fermée par le serveur — authentification refusée (code 4401$why)"
                    4403 -> "WebSocket fermée par le serveur — accès interdit (code 4403$why)"
                    else -> "WebSocket fermée par le serveur (code $code$why)"
                }
                lastDisconnect = msg
                opened.completeExceptionally(HermesWebException(msg, code))
                if (gen == generation) drop(msg)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = if (response != null) "WebSocket refusé (HTTP ${response.code})" else "Connexion perdue — " + NetErrors.describe(t)
                lastDisconnect = msg
                opened.completeExceptionally(HermesWebException(msg, response?.code))
                if (gen == generation) drop(msg)
            }
        })
        socket = ws
        withTimeoutOrNull(15_000) { opened.await() } ?: run { ws.cancel(); throw HermesWebException("Aucune ouverture WebSocket en 15 s") }
        lastInbound = System.currentTimeMillis()
        // gateway.ready décide du contrat ; un ancien serveur peut ne pas l'émettre (→ legacy).
        val canonical = withTimeoutOrNull(8_000) { ready.await() } ?: false
        // La socket a pu être fermée pendant l'attente de gateway.ready : ne pas se déclarer connecté.
        if (socket !== ws || gen != generation) {
            throw HermesWebException(lastDisconnect ?: "WebSocket fermée juste après l'ouverture")
        }
        readyReceived = ready.isCompleted
        _state.value = WebState.Connected(canonical)
    }

    /** Dernière cause de déconnexion (code / motif de fermeture), pour le diagnostic. */
    @Volatile var lastDisconnect: String? = null
        private set

    /** gateway.ready reçu sur la connexion courante (sinon le contrat legacy est supposé). */
    @Volatile var readyReceived = false
        private set

    private fun drop(message: String) {
        heartbeatJob?.cancel()
        socket = null
        val err = HermesWebException(message)
        pending.values.forEach { it.completeExceptionally(err) }
        pending.clear()
        if (_state.value !is WebState.Failed) _state.value = WebState.Disconnected
    }

    /** Une frame WebSocket peut contenir plusieurs objets JSON séparés par des sauts de ligne. */
    private fun onText(text: String, ready: CompletableDeferred<Boolean>) {
        lastInbound = System.currentTimeMillis()
        for (line in text.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val frame = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: continue
            handleFrame(frame, ready)
        }
    }

    private fun handleFrame(frame: JsonObject, ready: CompletableDeferred<Boolean>) {
        val id = frame["id"]
        val method = (frame["method"] as? JsonPrimitive)?.contentOrNull
        val idStr = (id as? JsonPrimitive)?.takeIf { it.isString }?.content
        // Requête serveur→client
        if (idStr != null && method != null && method != "event") {
            val params = frame["params"] as? JsonObject ?: JsonObject(emptyMap())
            _serverRequests.tryEmit(ServerRequest(idStr, method, params, replayed = false))
            return
        }
        // Réponse à l'un de nos appels
        if (id != null && id !is JsonNull) {
            val key = (id as JsonPrimitive).content
            val call = pending.remove(key) ?: return
            val err = frame["error"] as? JsonObject
            if (err != null) {
                val code = (err["code"] as? JsonPrimitive)?.intOrNull
                val message = (err["message"] as? JsonPrimitive)?.contentOrNull ?: "Erreur RPC"
                val reason = ((err["data"] as? JsonObject)?.get("reason") as? JsonPrimitive)?.contentOrNull
                call.completeExceptionally(HermesWebException(message, code, reason))
            } else {
                val result = frame["result"] ?: JsonNull
                deliverOpenRequests(result)
                call.complete(result)
            }
            return
        }
        // Notification event
        if (method == "event") {
            val p = frame["params"] as? JsonObject ?: return
            val type = (p["type"] as? JsonPrimitive)?.contentOrNull ?: return
            val payload = p["payload"] as? JsonObject ?: JsonObject(emptyMap())
            if (type == "gateway.ready") {
                if ((payload["heartbeat"] as? JsonPrimitive)?.booleanOrNull == true) startHeartbeat()
                advertiseCapabilities()
                ready.complete((payload["session_authority"] as? JsonPrimitive)?.booleanOrNull == true)
            }
            val sid = (p["session_id"] as? JsonPrimitive)?.contentOrNull ?: (payload["session_id"] as? JsonPrimitive)?.contentOrNull
            val generationValue = (p["execution_generation"] as? JsonPrimitive)?.longOrNull
                ?: (payload["execution_generation"] as? JsonPrimitive)?.longOrNull
            _events.tryEmit(GatewayEvent(type, sid, payload, (p["seq"] as? JsonPrimitive)?.longOrNull, generationValue))
        }
    }

    /** `session.resume` / `session.events.since` renvoient les demandes encore ouvertes (`open_requests`). */
    private fun deliverOpenRequests(result: JsonElement) {
        val open = (result as? JsonObject)?.get("open_requests") as? kotlinx.serialization.json.JsonArray ?: return
        for (e in open) {
            val o = e as? JsonObject ?: continue
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: continue
            val method = (o["method"] as? JsonPrimitive)?.contentOrNull ?: continue
            _serverRequests.tryEmit(ServerRequest(id, method, o["params"] as? JsonObject ?: JsonObject(emptyMap()), replayed = true))
        }
    }

    private fun advertiseCapabilities() {
        scope.launch {
            runCatching { request("client.capabilities", buildJsonObject { put("server_requests", true) }, 15_000, reconnect = false) }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        val ws = socket
        heartbeatJob = scope.launch {
            var n = 0
            while (isActive) {
                delay(15_000)
                if (socket !== ws) break
                if (System.currentTimeMillis() - lastInbound > 45_000) {
                    ws?.cancel(); drop("Heartbeat expiré"); break
                }
                ws?.send("""{"jsonrpc":"2.0","id":"heartbeat-${++n}","method":"gateway.ping","params":{}}""")
            }
        }
    }

    /** Appel JSON-RPC. Un timeout ne prouve pas que le serveur n'a rien exécuté. */
    suspend fun request(
        method: String,
        params: JsonObject = JsonObject(emptyMap()),
        timeoutMs: Long = 120_000,
        reconnect: Boolean = true,
    ): JsonElement {
        // Rien n'a encore été envoyé : se reconnecter (nouveau ticket) est sans risque de doublon.
        if (socket == null && reconnect) ensureConnected()
        val ws = socket ?: throw HermesWebException("Non connecté au serveur" + (lastDisconnect?.let { " — $it" } ?: ""))
        val id = "a${nextId.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonElement>()
        pending[id] = deferred
        val frame = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
        }
        if (!ws.send(frame.toString())) {
            pending.remove(id)
            throw HermesWebException("Envoi impossible (connexion fermée)")
        }
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            pending.remove(id)
            throw HermesWebException("Délai dépassé pour $method (${timeoutMs / 1000} s)")
        }
    }

    /** Réponse à une requête serveur→client ; la première réponse l'emporte. */
    fun respond(id: String, result: JsonObject) = sendAnswer(id, buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) })

    fun fail(id: String, code: Int, message: String) = sendAnswer(id, buildJsonObject {
        put("jsonrpc", "2.0"); put("id", id)
        put("error", buildJsonObject { put("code", code); put("message", message) })
    })

    private fun sendAnswer(id: String, frame: JsonObject) {
        if (!answered.add(id)) return
        socket?.send(frame.toString())
    }

    /** Déconnexion : ferme la socket et efface les cookies de CETTE connexion uniquement. */
    fun close(logout: Boolean = false) {
        generation++
        socket?.close(1000, null)
        drop("Fermé")
        _state.value = WebState.Disconnected
        if (logout) { cookieJar.clear(); loggedIn = false }
    }

    companion object {
        private val sharedHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(120, TimeUnit.SECONDS)
                .build()
        }
        const val MAX_DOWNLOAD_BYTES = 100L * 1024 * 1024

        fun normalizeBase(raw: String): HttpUrl {
            var s = raw.trim().trimEnd('/')
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
            s = s.removeSuffix("/api/ws").removeSuffix("/api")
            return try { s.toHttpUrl() } catch (e: IllegalArgumentException) { throw HermesWebException("URL invalide") }
        }
    }
}
