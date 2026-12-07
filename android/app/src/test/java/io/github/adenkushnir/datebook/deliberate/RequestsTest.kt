// Tests for Deliberate's requests: taking personal details out, the issue GitHub gets, reading its state back, the
// status words and file_request's checks
package io.github.adenkushnir.datebook.deliberate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Checks how a request is cleaned, filed and shown
class RequestsTest {
    private val request = Request(id = 3, title = "Transit plans to New York should take the train",
        text = "A transit plan to a show in New York took a bus. It should go by train.", createdAt = 1)

    // Links, email addresses and long numbers never reach a public issue
    @Test
    fun scrubsPersonalDetails() {
        val text = "Add https://boxoffice.example.com/view-tickets/3f1b68ec to the plan, mail sam@example.com " +
            "or call (732) 555-0142, tracking 1Z999AA10123456784"
        val clean = scrubbed(text, MAX_REQUEST_TEXT)
        assertFalse(clean.contains("boxoffice"))
        assertFalse(clean.contains("sam@example.com"))
        assertFalse(clean.contains("555"))
        assertFalse(clean.contains("0123456784"))
        assertTrue(clean.contains("[link]") && clean.contains("[email]") && clean.contains("[number]"))
    }

    // Plain words, short numbers and times are left alone, and long text is cut
    @Test
    fun keepsPlainWords() {
        assertEquals("Take train 7834 at 12:48 PM, not a bus", scrubbed("Take train 7834  at 12:48 PM,\nnot a bus", 80))
        assertEquals(MAX_REQUEST_TITLE, scrubbed("word ".repeat(40), MAX_REQUEST_TITLE).length)
    }

    // A change becomes a scrubbed request that isn't filed yet
    @Test
    fun makesRequests() {
        val made = requestOf(Change(ACT_FILE_REQUEST, title = "Save trips  in Trips",
            text = "See www.example.com for what was wanted."), 42)
        assertEquals("Save trips in Trips", made.title)
        assertEquals("See [link] for what was wanted.", made.text)
        assertEquals(0, made.number)
        assertEquals(42L, made.createdAt)
    }

    // The issue has the title, the words with where it came from, and Deliberate's label
    @Test
    fun writesIssues() {
        val issue = issueBody(request, "1.3.0")
        assertEquals(request.title, issue["title"])
        assertTrue(issue["body"].toString().startsWith(request.text))
        assertTrue(issue["body"].toString().contains("Datebook 1.3.0"))
        assertEquals(listOf(REQUEST_LABEL), issue["labels"])
    }

    // GitHub's reply gives the issue's number and page, and whether it's open, built or closed
    @Test
    fun readsIssues() {
        val page = "https://github.com/adenkushnir/text-to-calendar/issues/12"
        val open = withIssue(request, """{"number": 12, "html_url": "$page", "state": "open"}""")
        assertEquals(12, open.number)
        assertEquals(page, open.url)
        assertEquals(REQUEST_OPEN, open.state)
        val built = withIssue(request, """{"number": 12, "state": "closed", "state_reason": "completed"}""")
        assertEquals(REQUEST_BUILT, built.state)
        val dropped = withIssue(request, """{"number": 12, "state": "closed", "state_reason": "not_planned"}""")
        assertEquals(REQUEST_CLOSED, dropped.state)
        assertEquals(request, withIssue(request, """{"message": "Bad credentials"}"""))
        assertEquals(request, withIssue(request, "not json"))
    }

    // The status says whether it's filed, and its issue number once it is
    @Test
    fun wordsStatus() {
        assertEquals("Not filed yet", requestStatus(request))
        assertEquals("Open · #12", requestStatus(request.copy(number = 12)))
        assertEquals("Built · #12", requestStatus(request.copy(number = 12, state = REQUEST_BUILT)))
        assertEquals("Closed · #12", requestStatus(request.copy(number = 12, state = REQUEST_CLOSED)))
        assertTrue(requestLine(request.copy(number = 12)).startsWith("id 3 · Open · #12 · Transit plans"))
    }

    // file_request needs a title and what's needed
    @Test
    fun checksFileRequest() {
        assertNull(problemWith(Change(ACT_FILE_REQUEST, title = "Trains to NYC", text = "Take the train.")))
        assertNotNull(problemWith(Change(ACT_FILE_REQUEST, title = "Trains to NYC")))
        assertNotNull(problemWith(Change(ACT_FILE_REQUEST, text = "Take the train.")))
    }
}
