package io.github.cst1.remindr.desktop.caldav

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

class CalDavException(message: String) : Exception(message)

class CalDav(base: String, private val user: String, private val password: String) {
    data class Calendar(val url: String, val name: String, val color: Int?, val writable: Boolean)

    data class Event(val href: String, val etag: String?, val calendar: Calendar, val ics: IcsEvent)

    private val root: URI = URI(normalize(base))
    private val http = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(10))
        .build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())

    private data class Response(val href: URI, val props: Map<String, Element>)

    private fun send(
        method: String,
        url: URI,
        body: String? = null,
        depth: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse<String> {
        val req = HttpRequest.newBuilder(url)
            .timeout(Duration.ofSeconds(30))
            .header("Authorization", auth)
            .apply {
                depth?.let { header("Depth", it) }
                if (body != null && !headers.containsKey("Content-Type")) header("Content-Type", "application/xml; charset=utf-8")
                headers.forEach { (k, v) -> header(k, v) }
            }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        val r = http.send(req, HttpResponse.BodyHandlers.ofString())
        when (r.statusCode()) {
            401, 403 -> throw CalDavException("The server rejected the username or app password")
            404 -> throw CalDavException("Nothing at ${url.path}. Check the server URL")
        }
        if (r.statusCode() >= 400) throw CalDavException("$method ${url.path} failed: HTTP ${r.statusCode()}")
        return r
    }

    private fun propfind(url: URI, depth: Int, props: String): List<Response> {
        val body = """<?xml version="1.0" encoding="utf-8"?>
            |<d:propfind xmlns:d="DAV:" xmlns:c="$CALDAV" xmlns:ic="$APPLE"><d:prop>$props</d:prop></d:propfind>""".trimMargin()
        val r = send("PROPFIND", url, body, depth.toString())
        return multistatus(URI(r.uri().toString()), r.body())
    }

    private fun multistatus(base: URI, xml: String): List<Response> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = runCatching { factory.newDocumentBuilder().parse(xml.byteInputStream()) }
            .getOrElse { throw CalDavException("The server's answer isn't CalDAV. Is this the DAV URL?") }
        return doc.getElementsByTagNameNS(DAV, "response").elements().mapNotNull { resp ->
            val href = resp.child(DAV, "href")?.textContent?.trim() ?: return@mapNotNull null
            val props = mutableMapOf<String, Element>()
            resp.children(DAV, "propstat").forEach { ps ->
                val status = ps.child(DAV, "status")?.textContent.orEmpty()
                if (" 200 " !in "$status ") return@forEach
                ps.child(DAV, "prop")?.childElements()?.forEach { props[it.localName] = it }
            }
            Response(base.resolve(href), props)
        }
    }

    private fun Element.hrefIn(): URI? = child(DAV, "href")?.textContent?.trim()?.let { root.resolve(it) }

    suspend fun discover(): List<Calendar> = withContext(Dispatchers.IO) {
        val start = propfind(root, 0, "<d:current-user-principal/><c:calendar-home-set/><d:resourcetype/>").firstOrNull()
        val principal = start?.props?.get("current-user-principal")?.hrefIn() ?: root
        val home = start?.props?.get("calendar-home-set")?.hrefIn()
            ?: propfind(principal, 0, "<c:calendar-home-set/>").firstOrNull()?.props?.get("calendar-home-set")?.hrefIn()
            ?: principal
        propfind(
            home, 1,
            "<d:displayname/><d:resourcetype/><ic:calendar-color/><c:supported-calendar-component-set/><d:current-user-privilege-set/>",
        ).mapNotNull { r ->
            val type = r.props["resourcetype"] ?: return@mapNotNull null
            if (type.child(CALDAV, "calendar") == null) return@mapNotNull null
            val comps = r.props["supported-calendar-component-set"]?.children(CALDAV, "comp")?.map { it.getAttribute("name").uppercase() }
            if (comps != null && comps.isNotEmpty() && "VEVENT" !in comps) return@mapNotNull null
            val privileges = r.props["current-user-privilege-set"]?.getElementsByTagNameNS(DAV, "privilege")?.elements()
                ?.flatMap { it.childElements() }?.map { it.localName }?.toSet()
            Calendar(
                url = r.href.toString(),
                name = r.props["displayname"]?.textContent?.trim()?.ifBlank { null } ?: r.href.path.trimEnd('/').substringAfterLast('/'),
                color = r.props["calendar-color"]?.textContent?.let(::parseColor),
                writable = privileges == null || privileges.any { it in setOf("all", "write", "write-content", "bind") },
            )
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun events(calendar: Calendar, from: Instant, to: Instant, zone: ZoneId): List<Event> = withContext(Dispatchers.IO) {
        val s = Ics.stamp(from)
        val e = Ics.stamp(to)
        val body = """<?xml version="1.0" encoding="utf-8"?>
            |<c:calendar-query xmlns:d="DAV:" xmlns:c="$CALDAV">
            |<d:prop><d:getetag/><c:calendar-data><c:expand start="$s" end="$e"/></c:calendar-data></d:prop>
            |<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VEVENT"><c:time-range start="$s" end="$e"/></c:comp-filter></c:comp-filter></c:filter>
            |</c:calendar-query>""".trimMargin()
        val r = send("REPORT", URI(calendar.url), body, "1")
        multistatus(URI(calendar.url), r.body()).flatMap { resp ->
            val data = resp.props["calendar-data"]?.textContent ?: return@flatMap emptyList()
            val etag = resp.props["getetag"]?.textContent?.trim()
            Ics.events(data, zone).map { Event(resp.href.toString(), etag, calendar, it) }
        }
    }

    suspend fun create(calendar: Calendar, ics: (uid: String) -> String): String = withContext(Dispatchers.IO) {
        val uid = UUID.randomUUID().toString()
        val url = URI(calendar.url.trimEnd('/') + "/").resolve("$uid.ics")
        send("PUT", url, ics(uid), headers = mapOf("Content-Type" to "text/calendar; charset=utf-8", "If-None-Match" to "*"))
        url.toString()
    }

    suspend fun fetch(href: String): Pair<String, String?> = withContext(Dispatchers.IO) {
        val r = send("GET", URI(href))
        r.body() to r.headers().firstValue("ETag").orElse(null)
    }

    suspend fun update(href: String, ics: String, etag: String?) = withContext(Dispatchers.IO) {
        val headers = buildMap {
            put("Content-Type", "text/calendar; charset=utf-8")
            etag?.let { put("If-Match", it) }
        }
        val r = runCatching { send("PUT", URI(href), ics, headers = headers) }
        r.exceptionOrNull()?.let { if (it.message?.contains("412") == true) throw CalDavException("The event changed on the server. Refresh and try again") else throw it }
    }

    suspend fun delete(href: String, etag: String?) = withContext(Dispatchers.IO) {
        send("DELETE", URI(href), headers = etag?.let { mapOf("If-Match" to it) } ?: emptyMap())
    }

    companion object {
        const val DAV = "DAV:"
        const val CALDAV = "urn:ietf:params:xml:ns:caldav"
        const val APPLE = "http://apple.com/ns/ical/"

        fun normalize(raw: String): String {
            val t = raw.trim()
            val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(t)) t else "https://$t"
            val uri = runCatching { URI(withScheme) }.getOrNull()
            if (uri?.host.isNullOrBlank()) throw CalDavException("Enter a server URL, like https://cloud.example.com/remote.php/dav")
            return if (uri!!.path.isNullOrEmpty() || uri.path == "/") withScheme.trimEnd('/') + "/.well-known/caldav" else withScheme
        }

        fun parseColor(raw: String): Int? {
            val hex = raw.trim().removePrefix("#")
            val rgb = when (hex.length) {
                6, 8 -> hex.substring(0, 6)
                3 -> hex.map { "$it$it" }.joinToString("")
                else -> return null
            }
            return rgb.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
        }
    }
}

private fun org.w3c.dom.NodeList.elements(): List<Element> = (0 until length).mapNotNull { item(it) as? Element }

private fun Element.childElements(): List<Element> = childNodes.elements()

private fun Element.children(ns: String, name: String): List<Element> = childElements().filter { it.namespaceURI == ns && it.localName == name }

private fun Element.child(ns: String, name: String): Element? = children(ns, name).firstOrNull()
