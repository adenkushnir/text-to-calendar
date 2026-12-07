// Deliberate's requests: things it couldn't do or the app got wrong, filed (once you confirm) as public GitHub issues
// on Datebook's repo for the developer, with nothing personal in them; kept on the phone with each one's issue and
// whether it's open or built
package io.github.adenkushnir.datebook.deliberate
import android.content.Context
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.net.HttpURLConnection
import java.net.URL
const val REQUESTS_REPO = "adenkushnir/text-to-calendar"
const val REQUEST_LABEL = "deliberate"
const val REQUEST_OPEN = "open"
const val REQUEST_BUILT = "built"
const val REQUEST_CLOSED = "closed"
const val MAX_REQUEST_TITLE = 80
const val MAX_REQUEST_TEXT = 600
private const val GITHUB_API = "https://api.github.com"
private const val TIMEOUT_MILLIS = 15_000
private const val KEEP_REQUESTS = 200
private val MAPPER = jacksonObjectMapper()
private val WEB_LINKS = Regex("(?i)\\b(https?://|www\\.)\\S+")
private val EMAILS = Regex("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")
private val LONG_NUMBERS = Regex("\\+?\\d[\\d\\s().-]{6,}\\d")  // phone, tracking, card and confirmation numbers

// One request: its short name and what's needed, when it was made, its GitHub issue (0 and "" until it's filed) and
// whether it's open, built or closed
data class Request(
    val id: Long = 0,
    val title: String = "",
    val text: String = "",
    val createdAt: Long = 0,
    val number: Int = 0,
    val url: String = "",
    val state: String = REQUEST_OPEN,
)

// Keeps Deliberate's requests on the phone, the newest first
class RequestStore(context: Context) {
    private val prefs = context.getSharedPreferences("datebook-requests", Context.MODE_PRIVATE)

    // Every request, the newest first
    fun all(): List<Request> {
        val saved = prefs.getString("requests", null) ?: return emptyList()
        return runCatching { MAPPER.readValue<List<Request>>(saved) }.getOrDefault(emptyList())
    }

    // Keep a new request and return it with its id
    fun add(request: Request): Request {
        val kept = request.copy(id = prefs.getLong("next", 1))
        save(listOf(kept) + all())
        prefs.edit().putLong("next", kept.id + 1).apply()
        return kept
    }

    // Save a changed request over its old version
    fun update(request: Request) {
        save(all().map { if (it.id == request.id) request else it })
    }

    // Forget a request
    fun remove(id: Long) {
        save(all().filter { it.id != id })
    }

    // Return one request by id (null when it's gone)
    fun request(id: Long): Request? {
        return all().firstOrNull { it.id == id }
    }

    // Write the list, keeping only the latest ones
    private fun save(requests: List<Request>) {
        prefs.edit().putString("requests", MAPPER.writeValueAsString(requests.take(KEEP_REQUESTS))).apply()
    }
}

// A request's words with anything personal taken out before they're made public: web links, email addresses and long
// numbers (phone, tracking and confirmation numbers); cut to a length
fun scrubbed(text: String, limit: Int): String {
    val clean = LONG_NUMBERS.replace(EMAILS.replace(WEB_LINKS.replace(text, "[link]"), "[email]"), "[number]")
    return clean.replace(Regex("\\s+"), " ").trim().take(limit)
}

// The request a change makes, scrubbed, not filed yet
fun requestOf(change: Change, nowMillis: Long): Request {
    return Request(title = scrubbed(change.title, MAX_REQUEST_TITLE), text = scrubbed(change.text, MAX_REQUEST_TEXT),
        createdAt = nowMillis)
}

// The issue GitHub gets for a request: its title, its words with where it came from, and Deliberate's label
fun issueBody(request: Request, version: String): Map<String, Any> {
    val body = "${request.text}\n\n_Filed from Deliberate in Datebook $version. Summary only, written by Claude._"
    return mapOf("title" to request.title, "body" to body, "labels" to listOf(REQUEST_LABEL))
}

// A request with what GitHub says about its issue (number, page and state): closed as done is built, closed any other
// way is closed; unchanged when the reply can't be read
fun withIssue(request: Request, json: String): Request {
    val issue = runCatching { ObjectMapper().readTree(json) }.getOrNull() ?: return request
    val number = issue.path("number").asInt(0)

    // Not an issue (an error reply)
    if (number == 0) {
        return request
    }
    val state = when {
        issue.path("state").asText("") != "closed" -> REQUEST_OPEN
        issue.path("state_reason").asText("") == "not_planned" -> REQUEST_CLOSED
        else -> REQUEST_BUILT
    }
    return request.copy(number = number, url = issue.path("html_url").asText(""), state = state)
}

// A request's status in words: "Not filed yet", "Open · #12", "Built · #12" or "Closed · #12"
fun requestStatus(request: Request): String {
    // Not on GitHub yet
    if (request.number == 0) {
        return "Not filed yet"
    }
    val word = when (request.state) {
        REQUEST_BUILT -> "Built"
        REQUEST_CLOSED -> "Closed"
        else -> "Open"
    }
    return "$word · #${request.number}"
}

// One request in words for Claude, so it doesn't ask for the same thing twice
fun requestLine(request: Request): String {
    return "id ${request.id} · ${requestStatus(request)} · ${request.title}: ${request.text}"
}

// Datebook's version, like "1.3.0" ("" when it can't be read)
fun appVersion(context: Context): String {
    return runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        .orEmpty()
}

// Call GitHub's API with the token and return the reply; throws when GitHub refuses or can't be reached
private fun gitHub(method: String, path: String, token: String, body: Map<String, Any>? = null): String {
    val connection = URL("$GITHUB_API$path").openConnection() as HttpURLConnection
    connection.requestMethod = method
    connection.connectTimeout = TIMEOUT_MILLIS
    connection.readTimeout = TIMEOUT_MILLIS
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    connection.setRequestProperty("Authorization", "Bearer $token")
    connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
    connection.setRequestProperty("User-Agent", "Datebook")

    // Always close the connection, even when the request fails
    try {
        // Send the body when there is one
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(MAPPER.writeValueAsBytes(body)) }
        }
        val ok = connection.responseCode in 200..299
        val stream = if (ok) connection.inputStream else connection.errorStream  // the error explains a refusal
        val reply = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(ok) { "GitHub error ${connection.responseCode}: ${reply.take(160)}" }
        return reply
    } finally {
        connection.disconnect()
    }
}

// Check a GitHub token by reading the repo's issues with it; returns what's wrong, or null when it works
fun gitHubTokenProblem(token: String): String? {
    // Any refusal or network problem is the reason
    return try {
        gitHub("GET", "/repos/$REQUESTS_REPO/issues?per_page=1", token)
        null
    } catch (error: Exception) {  // a wrong token, no access to the repo, or no internet
        error.message ?: "GitHub couldn't be reached"
    }
}

// File a request as an issue and return it with its number and page; throws when GitHub refuses
fun fileRequest(token: String, request: Request, version: String): Request {
    return withIssue(request, gitHub("POST", "/repos/$REQUESTS_REPO/issues", token, issueBody(request, version)))
}

// Close a request's issue as not planned (Deliberate's Undo); throws when GitHub refuses
fun withdrawRequest(token: String, request: Request) {
    gitHub("PATCH", "/repos/$REQUESTS_REPO/issues/${request.number}", token,
        mapOf("state" to "closed", "state_reason" to "not_planned"))
}

// Bring the phone's requests up to date with GitHub: file the ones not filed yet and read whether each open one was
// built or closed; one that can't be reached is left as it is. Returns the requests afterwards. This waits on the
// network, so call it off the main thread
fun syncRequests(store: RequestStore, token: String?, version: String): List<Request> {
    // Nothing to ask without a token
    if (token.isNullOrBlank()) {
        return store.all()
    }

    // Each request that isn't settled yet
    for (request in store.all().filter { it.number == 0 || it.state == REQUEST_OPEN }) {
        // A request GitHub can't be asked about now waits for the next time
        try {
            val fresh = if (request.number == 0) fileRequest(token, request, version)
                else withIssue(request, gitHub("GET", "/repos/$REQUESTS_REPO/issues/${request.number}", token))

            // Keep what changed: its new issue, or that it was built or closed
            if (fresh != request) {
                store.update(fresh)
            }
        } catch (error: Exception) {  // no internet, or GitHub refused
            android.util.Log.w("Datebook", "request sync failed: ${error.message}")
        }
    }
    return store.all()
}
