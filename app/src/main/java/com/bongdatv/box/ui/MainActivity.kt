package com.bongdatv.box.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import coil.Coil
import coil.ImageLoader
import coil.decode.SvgDecoder
import com.bongdatv.box.R
import com.bongdatv.box.data.MatchScraper
import com.bongdatv.box.data.PrefsManager
import com.bongdatv.box.data.SmartDns
import com.bongdatv.box.databinding.ActivityMainBinding
import com.bongdatv.box.model.MatchCategory
import com.bongdatv.box.model.MatchItem
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import kotlin.coroutines.resume

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private val scraper = MatchScraper()
    private lateinit var matchAdapter: MatchAdapter

    private var allMatches: List<MatchItem> = emptyList()
    private var selectedCategory: MatchCategory = MatchCategory.LIVE
    private var scraperWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Tai anh logo doi bong ho tro SVG + vuot chan DNS qua SmartDns
        val imageHttpClient = OkHttpClient.Builder()
            .dns(SmartDns())
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .okHttpClient(imageHttpClient)
                .components { add(SvgDecoder.Factory()) }
                .build()
        )

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        setupRecyclerView()
        setupTopNavigation()
        updateDomainLabel()

        selectCategory(MatchCategory.LIVE)
        loadMatchesFromWeb()
    }

    private fun setupRecyclerView() {
        matchAdapter = MatchAdapter { match ->
            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_MATCH_URL, match.matchUrl)
                putExtra(PlayerActivity.EXTRA_MATCH_TITLE, match.matchTitle)
            }
            startActivity(intent)
        }
        binding.rvMatches.layoutManager = GridLayoutManager(this, 3)
        binding.rvMatches.adapter = matchAdapter
    }

    private fun setupTopNavigation() {
        binding.btnTabLive.setOnClickListener { selectCategory(MatchCategory.LIVE) }
        binding.btnTabUpcoming.setOnClickListener { selectCategory(MatchCategory.UPCOMING) }
        binding.btnTabSchedule.setOnClickListener { selectCategory(MatchCategory.SCHEDULE) }
        binding.btnRefresh.setOnClickListener { loadMatchesFromWeb() }
        binding.btnDomainSettings.setOnClickListener { showDomainSettingsDialog() }
    }

    private fun selectCategory(category: MatchCategory) {
        selectedCategory = category
        binding.btnTabLive.isSelected = (category == MatchCategory.LIVE)
        binding.btnTabUpcoming.isSelected = (category == MatchCategory.UPCOMING)
        binding.btnTabSchedule.isSelected = (category == MatchCategory.SCHEDULE)
        renderFilteredList()
    }

    private fun updateDomainLabel() {
        binding.tvCurrentDomain.text = prefs.getBaseUrl()
            .removePrefix("https://")
            .removePrefix("http://")
    }

    private fun loadMatchesFromWeb() {
        val baseUrl = prefs.getBaseUrl()
        updateDomainLabel()
        showLoadingState(getString(R.string.status_loading))

        lifecycleScope.launch {
            var fetched = scraper.fetchAllMatchesHttp(baseUrl)

            if (fetched.isEmpty()) {
                fetched = fetchMatchesViaRenderedDom(baseUrl)
            }

            allMatches = fetched

            if (allMatches.isNotEmpty() &&
                allMatches.none { it.category == selectedCategory }
            ) {
                val firstAvailable = allMatches.first().category
                selectCategory(firstAvailable)
            } else {
                renderFilteredList()
            }
        }
    }

    private fun renderFilteredList() {
        if (allMatches.isEmpty()) {
            matchAdapter.submitList(emptyList())
            val msg = "Chưa lấy được danh sách trận đấu từ ${prefs.getBaseUrl()}.\n" +
                "Hãy kiểm tra mạng TV Box, bấm 'Làm mới' hoặc đổi tên miền mới trong 'Nguồn Web'."
            showEmptyState(msg)
            return
        }

        val filtered = when (selectedCategory) {
            MatchCategory.LIVE -> allMatches.filter { it.category == MatchCategory.LIVE }
            MatchCategory.UPCOMING -> allMatches.filter { it.category == MatchCategory.UPCOMING }
            MatchCategory.SCHEDULE -> {
                val sched = allMatches.filter { it.category == MatchCategory.SCHEDULE }
                sched.ifEmpty { allMatches.filter { it.category != MatchCategory.LIVE } }
            }
        }

        val liveCount = allMatches.count { it.category == MatchCategory.LIVE }
        val upCount = allMatches.count { it.category == MatchCategory.UPCOMING }
        val schCount = allMatches.count { it.category == MatchCategory.SCHEDULE }
            .let { if (it == 0) allMatches.count { m -> m.category != MatchCategory.LIVE } else it }

        binding.btnTabLive.text = "Đang diễn ra ($liveCount)"
        binding.btnTabUpcoming.text = "Sắp diễn ra ($upCount)"
        binding.btnTabSchedule.text = "Lịch trình ($schCount)"

        if (filtered.isEmpty()) {
            matchAdapter.submitList(emptyList())
            showEmptyState(getString(R.string.status_empty))
        } else {
            binding.layoutState.visibility = View.GONE
            binding.rvMatches.visibility = View.VISIBLE
            matchAdapter.submitList(filtered)
        }
    }

    private fun showLoadingState(message: String) {
        binding.rvMatches.visibility = View.GONE
        binding.layoutState.visibility = View.VISIBLE
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStateMessage.text = message
    }

    private fun showEmptyState(message: String) {
        binding.rvMatches.visibility = View.GONE
        binding.layoutState.visibility = View.VISIBLE
        binding.progressBar.visibility = View.GONE
        binding.tvStateMessage.text = message
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchMatchesViaRenderedDom(baseUrl: String): List<MatchItem> =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            var completed = false

            fun finishWith(result: List<MatchItem>) {
                if (completed) return
                completed = true
                cleanupScraperWebView()
                if (cont.isActive) cont.resume(result)
            }

            cleanupScraperWebView()
            val wv = WebView(this)
            scraperWebView = wv
            binding.hiddenScraperContainer.addView(wv)

            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadsImagesAutomatically = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            }

            val domExtractJs = """
                (function() {
                    var cards = document.querySelectorAll(
                        '.grid-matches__item, .match-card, .card-match, .match-item, .soccer-match, .box-match, a[href*="/truc-tiep"], a[href*="/xem-bong-da"], a[href*="/live/"]'
                    );
                    var out = [];
                    cards.forEach(function(el) {
                        var a = el.tagName === 'A' ? el : el.querySelector('a[href]');
                        if (!a && el.parentElement && el.parentElement.tagName === 'A') a = el.parentElement;
                        if (!a || !a.href) return;
                        var imgs = el.querySelectorAll('img');
                        var logos = [];
                        imgs.forEach(function(img) {
                            var s = img.currentSrc || img.getAttribute('data-src') || img.getAttribute('data-lazy-src') || img.src || '';
                            var low = (s + ' ' + img.className).toLowerCase();
                            if (s && low.indexOf('live') === -1 && low.indexOf('banner') === -1) logos.push(s);
                        });
                        var teamNodes = el.querySelectorAll('.team-name, .club-name, .name-team, .team__name, .grid-matches__team-name, [class*="team"] [class*="name"], .team span');
                        var names = [];
                        teamNodes.forEach(function(n) {
                            var t = (n.innerText || '').trim();
                            if (t.length >= 2 && t.length <= 42 && names.indexOf(t) === -1) names.push(t);
                        });
                        if (names.length < 2 && imgs.length >= 2) {
                            imgs.forEach(function(i) {
                                var alt = (i.alt || '').trim();
                                if (alt.length >= 2 && names.indexOf(alt) === -1) names.push(alt);
                            });
                        }
                        var leagueEl = el.querySelector('.league-name, .league, .tournament, .grid-matches__league, [class*="league"], [class*="giai"]');
                        var scoreEl = el.querySelector('.score, .result, [class*="score"]');
                        var timeEl = el.querySelector('.time, .date, .match-time, .status, [class*="time"]');
                        var txt = (el.innerText || '').toLowerCase();
                        var isLive = txt.indexOf('live') !== -1 || txt.indexOf('trực tiếp') !== -1 || txt.indexOf('đang đá') !== -1 || /\b\d{1,2}'/.test(txt);
                        if (names.length >= 1) {
                            out.push({
                                url: a.href,
                                home: names[0] || '',
                                away: names[1] || '',
                                homeLogo: logos[0] || '',
                                awayLogo: logos[1] || '',
                                league: leagueEl ? leagueEl.innerText.trim() : '',
                                score: scoreEl ? scoreEl.innerText.trim() : '',
                                time: timeEl ? timeEl.innerText.trim() : '',
                                isLive: isLive,
                                isSchedule: false
                            });
                        }
                    });
                    return JSON.stringify(out);
                })();
            """.trimIndent()

            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    handler.postDelayed({
                        if (completed) return@postDelayed
                        wv.evaluateJavascript(domExtractJs) { jsonResult ->
                            val parsed = scraper.parseJsonFromRenderedDom(jsonResult ?: "", baseUrl)
                            finishWith(parsed)
                        }
                    }, 2800L)
                }
            }

            handler.postDelayed({ finishWith(emptyList()) }, 9000L)
            wv.loadUrl(baseUrl)
        }

    private fun cleanupScraperWebView() {
        scraperWebView?.let { wv ->
            wv.stopLoading()
            binding.hiddenScraperContainer.removeAllViews()
            wv.destroy()
        }
        scraperWebView = null
    }

    private fun showDomainSettingsDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_domain_settings, null)
        val etDomain = dialogView.findViewById<EditText>(R.id.etDomainUrl)
        etDomain.setText(prefs.getBaseUrl())
        etDomain.setSelection(etDomain.text.length)

        AlertDialog.Builder(this)
            .setView(dialogView)
            .setPositiveButton("Lưu & Tải lại") { _, _ ->
                prefs.setBaseUrl(etDomain.text.toString())
                loadMatchesFromWeb()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    override fun onDestroy() {
        cleanupScraperWebView()
        super.onDestroy()
    }
}
