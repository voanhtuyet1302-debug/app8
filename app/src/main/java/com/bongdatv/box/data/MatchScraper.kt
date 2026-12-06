package com.bongdatv.box.data

import com.bongdatv.box.model.MatchCategory
import com.bongdatv.box.model.MatchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URL
import java.util.concurrent.TimeUnit

class MatchScraper {

    private val client = OkHttpClient.Builder()
        .dns(SmartDns())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetchAllMatchesHttp(baseUrl: String): List<MatchItem> = withContext(Dispatchers.IO) {
        val allResults = linkedMapOf<String, MatchItem>()

        // 1. Quet trang chu (chua Dang dien ra + Sap dien ra + Tam diem)
        fetchDocument(baseUrl)?.let { homeDoc ->
            parseDocumentMatches(homeDoc, baseUrl, defaultCategory = null).forEach { item ->
                allResults[item.matchUrl] = item
            }
        }

        // 2. Quet them trang Lich thi dau de lay tron ven muc Lich trinh
        val schedulePaths = listOf("/lich-thi-dau", "/lich-thi-dau-bong-da", "/lich-truc-tiep")
        for (path in schedulePaths) {
            val scheduleUrl = baseUrl.removeSuffix("/") + path
            val doc = fetchDocument(scheduleUrl) ?: continue
            val parsed = parseDocumentMatches(doc, scheduleUrl, defaultCategory = MatchCategory.SCHEDULE)
            if (parsed.isNotEmpty()) {
                parsed.forEach { item ->
                    if (!allResults.containsKey(item.matchUrl)) {
                        allResults[item.matchUrl] = item
                    }
                }
                break
            }
        }

        allResults.values.toList()
    }

    private fun fetchDocument(url: String): Document? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                )
                .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val finalBase = resp.request.url.toString()
                val html = resp.body?.string() ?: return null
                Jsoup.parse(html, finalBase)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parseDocumentMatches(
        doc: Document,
        baseUrl: String,
        defaultCategory: MatchCategory?
    ): List<MatchItem> {
        val list = mutableListOf<MatchItem>()
        val seenUrls = mutableSetOf<String>()

        val candidateSelectors = listOf(
            ".grid-matches__item",
            ".match-card",
            ".card-match",
            ".match-item",
            ".soccer-match",
            ".box-match",
            ".item-match",
            "a[href*='/truc-tiep']",
            "a[href*='/xem-bong-da']",
            "a[href*='/live/']",
            "a[href*='/tran-dau']"
        )

        val elements = mutableListOf<Element>()
        for (sel in candidateSelectors) {
            val found = doc.select(sel)
            if (found.isNotEmpty()) {
                elements.addAll(found)
            }
        }

        for (el in elements) {
            val linkEl = if (el.tagName() == "a") {
                el
            } else {
                el.selectFirst("a[href]") ?: el.parent()?.takeIf { it.tagName() == "a" }
            }
            val rawHref = linkEl?.attr("href")?.trim().orEmpty()
            if (rawHref.isBlank() || rawHref.startsWith("javascript:") || rawHref == "#") continue

            val matchUrl = resolveUrl(baseUrl, rawHref)
            if (!seenUrls.add(matchUrl)) continue

            val cardRoot = if (el.tagName() == "a" && el.children().isEmpty()) {
                el.parent() ?: el
            } else {
                el
            }
            val parsed = extractCardDetails(cardRoot, matchUrl, baseUrl, defaultCategory) ?: continue
            list.add(parsed)
        }

        return list
    }

    private fun extractCardDetails(
        card: Element,
        matchUrl: String,
        baseUrl: String,
        defaultCategory: MatchCategory?
    ): MatchItem? {
        val teamCandidates = card.select(
            ".team-name, .club-name, .name-team, .team__name, .grid-matches__team-name, " +
                "[class*=team] [class*=name], .home-name, .away-name, .team span, .teams .name"
        ).map { it.text().trim() }.filter { it.length in 2..45 }.distinct()

        var homeTeam = teamCandidates.getOrNull(0).orEmpty()
        var awayTeam = teamCandidates.getOrNull(1).orEmpty()

        val imgElements = card.select("img").filterNot { img ->
            val hint = (img.attr("class") + " " + img.attr("src") + " " + img.attr("data-src")).lowercase()
            hint.contains("live") || hint.contains("hot") || hint.contains("icon-tv") || hint.contains("banner")
        }

        val logos = imgElements.mapNotNull { img ->
            val src = sequenceOf(
                img.attr("data-src"),
                img.attr("data-lazy-src"),
                img.attr("data-original"),
                img.attr("src")
            ).firstOrNull { it.isNotBlank() && !it.startsWith("data:image/gif") }
            src?.let { resolveUrl(baseUrl, it) }
        }.distinct()

        val homeLogo = logos.getOrNull(0).orEmpty()
        val awayLogo = logos.getOrNull(1).orEmpty()

        if (homeTeam.isBlank() || awayTeam.isBlank()) {
            val altNames = imgElements.map { it.attr("alt").trim() }.filter { it.length in 2..40 }.distinct()
            if (altNames.size >= 2) {
                homeTeam = altNames[0]
                awayTeam = altNames[1]
            }
        }

        val rawTitle = card.selectFirst(".match-title, .title, h3, h4")?.text()?.trim()
            ?: card.attr("title").trim().ifBlank { card.text().trim() }

        if (homeTeam.isBlank() || awayTeam.isBlank()) {
            val splitRegex = Regex("""\s+(?:vs\.?|VS\.?|-|–)\s+""")
            val parts = rawTitle.split(splitRegex)
            if (parts.size >= 2) {
                homeTeam = parts[0].takeLast(32).trim()
                awayTeam = parts[1].take(32).trim()
            }
        }

        if (homeTeam.isBlank() && awayTeam.isBlank()) return null
        if (awayTeam.isBlank()) awayTeam = "Đội khách"

        val leagueName = card.selectFirst(
            ".league-name, .league, .tournament, .grid-matches__league, " +
                "[class*=league], [class*=tournament], [class*=giai]"
        )?.text()?.trim()?.takeIf { it.length in 2..60 }
            ?: findParentSectionLeague(card)
            ?: "Giải Bóng Đá"

        val scoreText = card.selectFirst(".score, .result, [class*=score]")?.text()?.trim().orEmpty()
        val timeText = card.selectFirst(".time, .date, .match-time, .status, [class*=time], [class*=status]")
            ?.text()?.trim().orEmpty()

        val fullCardLower = (card.text() + " " + card.className() + " " + findSectionHeading(card)).lowercase()
        val liveMinutePattern = Regex("""\b(\d{1,2}'|ht|hiệp\s*[12])\b""")
        val isLive = fullCardLower.contains("live") ||
            fullCardLower.contains("trực tiếp") ||
            fullCardLower.contains("đang đá") ||
            fullCardLower.contains("đang diễn ra") ||
            liveMinutePattern.containsMatchIn(fullCardLower)

        val category = when {
            isLive -> MatchCategory.LIVE
            defaultCategory != null -> defaultCategory
            fullCardLower.contains("lịch") || fullCardLower.contains("ngày mai") -> MatchCategory.SCHEDULE
            else -> MatchCategory.UPCOMING
        }

        val displayScore = when {
            scoreText.isNotBlank() && scoreText.length <= 9 -> scoreText
            isLive -> "LIVE"
            else -> "VS"
        }

        val displayTime = when {
            timeText.isNotBlank() && timeText.length <= 22 -> timeText
            isLive -> "Đang diễn ra"
            category == MatchCategory.UPCOMING -> "Sắp diễn ra"
            else -> "Lịch thi đấu"
        }

        val matchTitle = "$homeTeam vs $awayTeam"

        return MatchItem(
            id = matchUrl.hashCode().toString(),
            matchTitle = matchTitle,
            leagueName = leagueName,
            homeTeam = homeTeam,
            awayTeam = awayTeam,
            homeLogo = homeLogo,
            awayLogo = awayLogo,
            scoreOrVs = displayScore,
            timeOrStatus = displayTime,
            matchUrl = matchUrl,
            category = category
        )
    }

    private fun findParentSectionLeague(el: Element): String? {
        var cur: Element? = el.parent()
        var depth = 0
        while (cur != null && depth < 4) {
            val header = cur.selectFirst(".league-title, .section-title, h2, h3")?.text()?.trim()
            if (!header.isNullOrBlank() && header.length in 3..55 &&
                !header.lowercase().contains("trực tiếp bóng đá")
            ) {
                return header
            }
            cur = cur.parent()
            depth++
        }
        return null
    }

    private fun findSectionHeading(el: Element): String {
        var cur: Element? = el.parent()
        var depth = 0
        while (cur != null && depth < 5) {
            val h = cur.selectFirst("h1, h2, h3, .title-section, .heading")?.text()?.trim()
            if (!h.isNullOrBlank()) return h
            cur = cur.parent()
            depth++
        }
        return ""
    }

    fun parseJsonFromRenderedDom(jsonStr: String, baseUrl: String): List<MatchItem> {
        val items = mutableListOf<MatchItem>()
        if (jsonStr.isBlank() || jsonStr == "null") return items
        return try {
            val clean = if (jsonStr.startsWith("\"") && jsonStr.endsWith("\"")) {
                JSONTokener(jsonStr).nextValue().toString()
            } else {
                jsonStr
            }
            val arr = JSONArray(clean)
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val url = resolveUrl(baseUrl, obj.optString("url"))
                if (url.isBlank() || !seen.add(url)) continue
                val home = obj.optString("home").trim()
                val away = obj.optString("away").trim()
                if (home.isBlank() && away.isBlank()) continue

                val isLive = obj.optBoolean("isLive", false)
                val isSchedule = obj.optBoolean("isSchedule", false)
                val cat = when {
                    isLive -> MatchCategory.LIVE
                    isSchedule -> MatchCategory.SCHEDULE
                    else -> MatchCategory.UPCOMING
                }

                val safeAway = away.ifBlank { "Đội khách" }
                items.add(
                    MatchItem(
                        id = url.hashCode().toString(),
                        matchTitle = "$home vs $safeAway",
                        leagueName = obj.optString("league").ifBlank { "Giải Bóng Đá" },
                        homeTeam = home.ifBlank { "Đội nhà" },
                        awayTeam = safeAway,
                        homeLogo = resolveUrl(baseUrl, obj.optString("homeLogo")),
                        awayLogo = resolveUrl(baseUrl, obj.optString("awayLogo")),
                        scoreOrVs = obj.optString("score").ifBlank { if (isLive) "LIVE" else "VS" },
                        timeOrStatus = obj.optString("time").ifBlank {
                            if (isLive) "Đang diễn ra" else "Sắp diễn ra"
                        },
                        matchUrl = url,
                        category = cat
                    )
                )
            }
            items
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        return try {
            URL(URL(baseUrl), trimmed).toString()
        } catch (_: Exception) {
            baseUrl.removeSuffix("/") + "/" + trimmed.removePrefix("/")
        }
    }
}
