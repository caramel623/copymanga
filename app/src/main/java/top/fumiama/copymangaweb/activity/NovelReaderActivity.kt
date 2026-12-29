package top.fumiama.copymangaweb.activity

import android.app.Activity
import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Html
import android.text.TextUtils
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.ViewConfiguration
import top.fumiama.copymangaweb.tool.InsetsTools
import android.webkit.WebViewClient
import android.app.AlertDialog
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import android.webkit.WebView
import android.widget.*
import kotlinx.coroutines.*
import top.fumiama.copymangaweb.data.NovelRepository
import top.fumiama.copymangaweb.tool.EpubChapterReader
import top.fumiama.copymangaweb.tool.NovelChapterCodec
import top.fumiama.copymangaweb.tool.NovelDownloadStore
import top.fumiama.copymangaweb.tool.NovelReadingRecord
import top.fumiama.copymangaweb.tool.NovelReadingStore
import top.fumiama.copymangaweb.tool.NovelVerticalPager
import top.fumiama.copymangaweb.tool.PropertiesTools
import top.fumiama.copymangaweb.tool.NovelTraditional
import top.fumiama.copymangaweb.tool.VerticalPage
import java.io.File

class NovelReaderActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var textView: TextView
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var toolbar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var seek: SeekBar
    private lateinit var positionLabel: TextView
    private var seeking = false
    private var ready = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var pendingOffset: Int? = null
    private var verticalReading = false
    private var verticalParagraphs: List<String>? = null
    private var verticalPages: List<VerticalPage> = emptyList()
    private var verticalPageIndex = 0
    private var verticalAnchorOffset = 0
    private var verticalPendingOffset: Int? = null
    private var verticalRenderedPage = -1
    private var verticalRows = 0
    private var verticalBase = ""
    private var horizontalSwipe = false
    private var swipeAllowed = false
    private lateinit var properties: PropertiesTools
    private var loadedHtml: Pair<String, String>? = null
    private val slug by lazy { intent.getStringExtra(EXTRA_SLUG).orEmpty() }
    private val bookName by lazy { intent.getStringExtra(EXTRA_BOOK_NAME).orEmpty() }
    private val volumeId by lazy { intent.getStringExtra(EXTRA_VOLUME_ID).orEmpty() }
    private val volumeName by lazy { intent.getStringExtra(EXTRA_VOLUME_NAME).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        properties = PropertiesTools(File("$filesDir/settings.properties"))
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbar = createToolbar()
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        progress = ProgressBar(this).apply { isIndeterminate = true }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = android.view.Gravity.CENTER })
        textView = TextView(this).apply { setPadding(42, 32, 42, 72); setTextIsSelectable(true) }
        scroll = ScrollView(this).apply { addView(textView); visibility = View.GONE }
        webView = WebView(this).apply { visibility = View.GONE; settings.javaScriptEnabled = false; settings.builtInZoomControls = true; settings.displayZoomControls = false }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bottomBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bookmarks = LinearLayout(this)
        bookmarks.addView(Button(this).apply { text = "加入書籤"; setOnClickListener { addBookmark() } }, LinearLayout.LayoutParams(0, -2, 1f))
        bookmarks.addView(Button(this).apply { text = "書籤列表"; setOnClickListener { showBookmarks() } }, LinearLayout.LayoutParams(0, -2, 1f))
        bottomBar.addView(bookmarks)
        positionLabel = TextView(this).apply { gravity = android.view.Gravity.CENTER }
        bottomBar.addView(positionLabel)
        seek = SeekBar(this).apply {
            max = 1000; isEnabled = false
            contentDescription = "本卷閱讀進度"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar?) { seeking = true }
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    positionLabel.text = "本卷 ${value / 10f}%"
                    if (verticalReading && webView.visibility == View.VISIBLE) {
                        val last = (verticalPages.size - 1).coerceAtLeast(0)
                        jumpToVerticalPage(((value.toLong() * last + 500) / 1000).toInt())
                    } else {
                        jumpToOffset((maxOffset() * value / 1000f).toInt())
                    }
                }
                override fun onStopTrackingTouch(bar: SeekBar?) { seeking = false; updateProgress() }
            })
        }
        bottomBar.addView(seek)
        root.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        toolbar.visibility = View.GONE; bottomBar.visibility = View.GONE
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateProgress() }
        webView.setOnScrollChangeListener { _, _, _, _, _ -> updateProgress() }
        textView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateProgress() }
        webView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (verticalReading && webView.visibility == View.VISIBLE && verticalParagraphs != null &&
                (r - l != or - ol || b - t != ob - ot)) {
                webView.post { repaginateVertical() }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                view.post {
                    if (verticalReading) {
                        view.scrollTo(0, 0)
                        view.invalidate()
                    } else {
                        pendingOffset?.let { jumpToOffset(it); pendingOffset = null }
                        updateProgress()
                    }
                }
            }
        }
        setContentView(root)
        applyAppearance()
        applyAvoidBars()
        load()
    }

    private fun readerBarFlags(): Int {
        val dark = properties["novelTheme"] != "light"
        var flags = 0
        flags = if (dark) flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            flags = if (dark) flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        return flags
    }

    private fun applyAvoidBars() {
        val barBackground = when (properties["novelTheme"]) {
            "dark" -> Color.rgb(38, 38, 38)
            "black" -> Color.BLACK
            else -> Color.rgb(250, 247, 238)
        }
        window.statusBarColor = barBackground
        window.navigationBarColor = barBackground
        if (properties["novelAvoidBars"] != "false") {
            window.decorView.systemUiVisibility = readerBarFlags()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
            InsetsTools.applyReaderContentInsets(this, root)
        } else {
            window.decorView.systemUiVisibility = readerBarFlags()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
            InsetsTools.clearReaderContentInsets(this, root)
        }
    }

    private fun createToolbar(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(8, 8, 8, 8)
        addView(Button(this@NovelReaderActivity).apply { text = "A−"; setOnClickListener { adjustNumber("novelFontSize", -1f, 12f, 36f) } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@NovelReaderActivity).apply { text = "A+"; setOnClickListener { adjustNumber("novelFontSize", 1f, 12f, 36f) } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@NovelReaderActivity).apply { text = "行距−"; setOnClickListener { adjustNumber("novelLineSpacing", -0.1f, 1f, 2.5f) } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@NovelReaderActivity).apply { text = "行距+"; setOnClickListener { adjustNumber("novelLineSpacing", 0.1f, 1f, 2.5f) } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@NovelReaderActivity).apply { text = "底色"; setOnClickListener { cycleTheme() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private data class ReaderChapter(
        val kind: String,
        val base: String,
        val body: String,
        val preConverted: Boolean = false,
        val scrollY: Int = 0,
        val scrollX: Int = 0
    )

    private fun offlineChapter(): ReaderChapter? {
        return try {
            val store = NovelDownloadStore(this)
            val record = store.recordFor(slug) ?: return null
            val epub = store.fileFor(record) ?: return null
            val index = record.volumeIds.indexOf(volumeId)
            if (index < 0) return null
            val reader = EpubChapterReader(epub)
            val body = reader.readChapter(reader.chapterHrefs()[index])
            ReaderChapter(
                if (NovelChapterCodec.isPlain(body)) "offline-plain" else "offline-html",
                "", body, record.traditional
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun load() = scope.launch {
        val bookmarkY = intent.getIntExtra("bookmark_y", 0).takeIf { intent.hasExtra("bookmark_y") }
        val bookmarkCharX = intent.getIntExtra("bookmark_char_x", 0).takeIf { intent.hasExtra("bookmark_char_x") }
        val chapter = try {
            withContext(Dispatchers.IO) {
                val stored = if (bookmarkY == null && bookmarkCharX == null) {
                    NovelReadingStore(this@NovelReaderActivity).let {
                        it.awaitPendingWrites()
                        it.find(slug)?.takeIf { record -> record.volumeId == volumeId }
                    }
                } else null
                val savedY = bookmarkY ?: stored?.scrollY ?: 0
                val savedX = when {
                    bookmarkCharX != null -> bookmarkCharX
                    stored?.scrollXIsChar == true -> stored.scrollX
                    else -> 0
                }
                offlineChapter()?.copy(scrollY = savedY, scrollX = savedX) ?: run {
                    val repository = NovelRepository(this@NovelReaderActivity)
                    val metadata = repository.loadVolume(slug, volumeId)
                    val (contentType, body) = repository.loadResource(metadata.address, metadata.encoding)
                    ReaderChapter(contentType, metadata.address, body, scrollY = savedY, scrollX = savedX)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            progress.visibility = View.GONE
            Toast.makeText(this@NovelReaderActivity, "載入正文失敗：${error.message}", Toast.LENGTH_LONG).show()
            return@launch
        }
        progress.visibility = View.GONE
        val (kind, base, originalBody, preConverted, savedY, savedX) = chapter
        val plain = if (kind == "offline-plain") NovelChapterCodec.toPlainText(originalBody) else originalBody
        val body = withContext(Dispatchers.Default) {
            if (preConverted) plain else toTraditionalIfEnabled(plain)
        }
        val trimmed = body.trimStart()
        val isHtml = kind == "offline-html" || kind.contains("html") ||
            trimmed.startsWith("<!doctype", true) || trimmed.startsWith("<html", true)
        verticalReading = properties["novelVertical"] == "true"
        webView.settings.setSupportZoom(!verticalReading)
        webView.settings.builtInZoomControls = !verticalReading
        if (verticalReading) {
            webView.settings.textZoom = 100
            verticalParagraphs = withContext(Dispatchers.Default) {
                if (isHtml) htmlToParagraphs(body) else NovelVerticalPager.paragraphs(body)
            }
            verticalBase = base
            verticalPages = emptyList()
            verticalPageIndex = 0
            verticalAnchorOffset = savedX
            verticalPendingOffset = savedX
            verticalRenderedPage = -1
            webView.visibility = View.VISIBLE
            scroll.visibility = View.GONE
            webView.post { repaginateVertical() }
        } else if (isHtml) {
            webView.visibility = View.VISIBLE
            scroll.visibility = View.GONE
            loadedHtml = base to body
            pendingOffset = savedY
            ready = true; seek.isEnabled = true
            loadStyledHtml()
        } else {
            scroll.visibility = View.VISIBLE
            textView.text = body.replace("\r\n", "\n")
            ready = true; seek.isEnabled = true
            scroll.post { scroll.scrollTo(0, savedY); updateProgress() }
        }
    }

    private fun adjustNumber(key: String, delta: Float, min: Float, max: Float) {
        val fraction = if (scroll.visibility == View.VISIBLE && maxOffset() > 0) currentOffset().toFloat() / maxOffset() else 0f
        val fallback = if (key == "novelFontSize") 19f else 1.5f
        val value = ((properties[key].toFloatOrNull() ?: fallback) + delta).coerceIn(min, max)
        properties[key] = value.toString(); applyAppearance()
        if (scroll.visibility == View.VISIBLE) scroll.post { jumpToOffset((maxOffset() * fraction).toInt()); updateProgress() }
    }

    private fun cycleTheme() {
        val themes = listOf("light", "dark", "black")
        properties["novelTheme"] = themes[(themes.indexOf(properties["novelTheme"]).coerceAtLeast(0) + 1) % themes.size]
        applyAppearance()
        applyAvoidBars()
    }

    private fun applyAppearance() {
        val font = properties["novelFontSize"].toFloatOrNull() ?: 19f
        val spacing = properties["novelLineSpacing"].toFloatOrNull() ?: 1.5f
        val (background, foreground, controlBackground) = when (properties["novelTheme"]) {
            "dark" -> Triple(Color.rgb(38, 38, 38), Color.rgb(232, 232, 232), Color.rgb(68, 68, 68))
            "black" -> Triple(Color.BLACK, Color.rgb(210, 210, 210), Color.rgb(30, 30, 30))
            else -> Triple(Color.rgb(250, 247, 238), Color.rgb(35, 35, 35), Color.rgb(230, 225, 214))
        }
        root.setBackgroundColor(background); scroll.setBackgroundColor(background); webView.setBackgroundColor(background)
        textView.setTextColor(foreground); textView.textSize = font; textView.setLineSpacing(0f, spacing)
        toolbar.setBackgroundColor(background)
        bottomBar.setBackgroundColor(background)
        positionLabel.setTextColor(foreground)
        fun tint(view: View) {
            if (view is Button) { view.setTextColor(foreground); view.backgroundTintList = ColorStateList.valueOf(controlBackground) }
            if (view is ViewGroup) for (i in 0 until view.childCount) tint(view.getChildAt(i))
        }
        tint(bottomBar)
        for (index in 0 until toolbar.childCount) {
            (toolbar.getChildAt(index) as? Button)?.apply {
                setTextColor(foreground)
                backgroundTintList = ColorStateList.valueOf(controlBackground)
            }
        }
        if (webView.visibility == View.VISIBLE) {
            if (verticalReading) {
                repaginateVertical(currentOffset())
            } else {
                pendingOffset = currentOffset()
                loadStyledHtml()
            }
        }
    }

    private fun webCssScale(): Float =
        // WebView CSS px scale can differ from Activity density when the device overrides per-app density.
        webView.scale.takeIf { it > 0.1f }
            ?: android.content.res.Resources.getSystem().displayMetrics.density.takeIf { it > 0.1f }
            ?: resources.displayMetrics.density.takeIf { it > 0.1f }
            ?: 1f

    private fun verticalFontCss(cssScale: Float): Pair<Float, Float> {
        val font = properties["novelFontSize"].toFloatOrNull() ?: 19f
        val spacing = properties["novelLineSpacing"].toFloatOrNull() ?: 1.5f
        val fontCss = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, font, resources.displayMetrics) / cssScale
        return fontCss to fontCss * spacing
    }

    private fun htmlThemeColors(): Pair<String, String> = when (properties["novelTheme"]) {
        "dark" -> "#262626" to "#e8e8e8"
        "black" -> "#000000" to "#d2d2d2"
        else -> "#faf7ee" to "#232323"
    }

    private fun htmlToParagraphs(html: String): List<String> {
        val body = Regex("<body\\b[^>]*>(.*)</body>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1) ?: html
        val cleaned = body
            .replace(Regex("<(head|script|style)\\b[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
        val text = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY)
        } else {
            @Suppress("DEPRECATION") Html.fromHtml(cleaned)
        }.toString().replace("\uFFFC", "")
        return NovelVerticalPager.paragraphs(text)
    }

    private fun verticalReady() =
        verticalReading && webView.visibility == View.VISIBLE && verticalParagraphs != null

    private fun repaginateVertical(preserveOffset: Int? = null) {
        if (!verticalReady()) return
        val paragraphs = verticalParagraphs ?: return
        val keep = preserveOffset ?: verticalPendingOffset ?: currentOffset()
        val width = webView.width
        val height = webView.height
        if (width <= 0 || height <= 0) {
            verticalPendingOffset = keep
            return
        }
        val cssScale = webCssScale()
        val (fontCss, pitchCss) = verticalFontCss(cssScale)
        val rows = (kotlin.math.floor((height / cssScale - VERTICAL_TOP_PAD * 2) / fontCss).toInt()).coerceAtLeast(3)
        val columns = (kotlin.math.floor((width / cssScale - VERTICAL_SIDE_PAD * 2) / pitchCss).toInt() - 1).coerceAtLeast(1)
        val pages = NovelVerticalPager.paginate(paragraphs, rows, columns)
        verticalRows = rows
        verticalPages = pages
        verticalPendingOffset = null
        verticalAnchorOffset = keep
        verticalPageIndex = NovelVerticalPager.pageForOffset(pages, keep)
        verticalRenderedPage = -1
        renderVerticalPage()
    }

    private fun renderVerticalPage() {
        if (!verticalReady() || verticalPages.isEmpty()) return
        val page = verticalPages[verticalPageIndex.coerceIn(verticalPages.indices)]
        val cssScale = webCssScale()
        val (fontCss, pitchCss) = verticalFontCss(cssScale)
        val (background, foreground) = htmlThemeColors()
        val columns = page.columns.joinToString("") { column ->
            "<div class=\"col\">${TextUtils.htmlEncode(column.text).replace(" ", "&nbsp;")}</div>"
        }
        val style = "html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;-webkit-text-size-adjust:100%;text-size-adjust:100%;}" +
            "body{box-sizing:border-box;padding:${VERTICAL_TOP_PAD}px ${VERTICAL_SIDE_PAD}px;background:$background;color:$foreground;" +
            "display:flex;flex-direction:row-reverse;justify-content:center;align-items:center;}" +
            ".col{flex:0 0 auto;width:${pitchCss}px;height:${verticalRows * fontCss}px;margin:0;padding:0;" +
            "font-size:${fontCss}px;line-height:${pitchCss}px;writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl;" +
            "text-orientation:mixed;white-space:nowrap;overflow:hidden;}"
        val html = "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">" +
            "<style>$style</style></head><body>$columns</body></html>"
        verticalRenderedPage = verticalPageIndex
        webView.loadDataWithBaseURL(verticalBase, html, "text/html", "UTF-8", null)
        ready = true; seek.isEnabled = true
        updateProgress()
    }

    private fun loadStyledHtml() {
        val (base, html) = loadedHtml ?: return
        val font = properties["novelFontSize"].toFloatOrNull() ?: 19f
        val spacing = properties["novelLineSpacing"].toFloatOrNull() ?: 1.5f
        val (background, foreground) = htmlThemeColors()
        val style = "<style>html,body{background:$background!important;color:$foreground!important;font-size:${font}px!important;line-height:$spacing!important;}img{max-width:100%;height:auto;}a{color:#6fa8dc;}</style>"
        val styled = if (html.contains("</head>", true))
            html.replace(Regex("</head>", RegexOption.IGNORE_CASE), "$style</head>")
        else style + html
        webView.loadDataWithBaseURL(base, styled, "text/html", "UTF-8", null)
    }

    private fun toTraditionalIfEnabled(text: String): String {
        return NovelTraditional.convertIfEnabled(properties, text)
    }

    override fun onPause() {
        super.onPause()
        val vertical = verticalReading && webView.visibility == View.VISIBLE
        val offset = currentOffset()
        if (ready) NovelReadingStore(applicationContext).saveAsync(
            NovelReadingRecord(
                slug, bookName, volumeId, volumeName,
                scrollY = if (vertical) 0 else offset,
                updatedAt = System.currentTimeMillis(),
                scrollX = if (vertical) offset else 0,
                scrollXIsChar = vertical
            )
        )
    }

    private fun maxOffset(): Int = when {
        webView.visibility == View.VISIBLE ->
            (webView.contentHeight * webView.scale - webView.height).toInt().coerceAtLeast(0)
        else -> (textView.height - scroll.height).coerceAtLeast(0)
    }

    private fun currentOffset(): Int = when {
        webView.visibility == View.VISIBLE && verticalReading ->
            if (verticalPages.isEmpty()) verticalPendingOffset ?: 0 else verticalAnchorOffset
        webView.visibility == View.VISIBLE -> webView.scrollY
        scroll.visibility == View.VISIBLE -> scroll.scrollY
        else -> 0
    }

    private fun jumpToOffset(offset: Int) {
        if (verticalReading && webView.visibility == View.VISIBLE) {
            if (verticalPages.isEmpty()) {
                verticalPendingOffset = offset
                return
            }
            jumpToVerticalPage(NovelVerticalPager.pageForOffset(verticalPages, offset))
            return
        }
        val target = offset.coerceIn(0, maxOffset())
        if (webView.visibility == View.VISIBLE) webView.scrollTo(0, target) else scroll.scrollTo(0, target)
    }

    private fun jumpToVerticalPage(index: Int) {
        if (verticalPages.isEmpty()) return
        val target = index.coerceIn(0, verticalPages.size - 1)
        verticalPageIndex = target
        verticalAnchorOffset = verticalPages[target].start
        if (target == verticalRenderedPage) {
            updateProgress()
            return
        }
        renderVerticalPage()
    }

    private fun pageSize(): Int =
        (if (webView.visibility == View.VISIBLE) webView.height else scroll.height).coerceAtLeast(1)

    private fun scrollForward() {
        if (verticalReading && webView.visibility == View.VISIBLE) {
            jumpToVerticalPage(verticalPageIndex + 1)
            return
        }
        jumpToOffset(currentOffset() + pageSize())
        updateProgress()
    }

    private fun scrollBack() {
        if (verticalReading && webView.visibility == View.VISIBLE) {
            jumpToVerticalPage(verticalPageIndex - 1)
            return
        }
        jumpToOffset(currentOffset() - pageSize())
        updateProgress()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (properties["novelVolTurn"] != "false") {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    scrollForward()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    scrollBack()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun updateProgress() {
        if (!seeking && ::seek.isInitialized) {
            val progress = if (webView.visibility == View.VISIBLE && verticalReading) {
                if (verticalPages.size <= 1) 0 else verticalPageIndex * 1000 / (verticalPages.size - 1)
            } else {
                val max = maxOffset()
                if (max <= 0) 0 else (currentOffset().toLong() * 1000 / max).toInt().coerceIn(0, 1000)
            }
            seek.progress = progress
            positionLabel.text = "本卷 ${progress / 10f}%"
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; downTime = event.eventTime; moved = false; horizontalSwipe = false
                swipeAllowed = verticalReading && webView.visibility == View.VISIBLE &&
                    !(toolbar.visibility == View.VISIBLE && event.y <= toolbar.bottom) &&
                    !(bottomBar.visibility == View.VISIBLE && event.y >= bottomBar.top)
            }
            MotionEvent.ACTION_POINTER_DOWN -> moved = true
            MotionEvent.ACTION_MOVE -> {
                if (horizontalSwipe) return true
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                val dx = event.x - downX
                val dy = event.y - downY
                if (swipeAllowed &&
                    kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                    horizontalSwipe = true
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel); cancel.recycle()
                    return true
                } else if (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) {
                    moved = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (horizontalSwipe) {
                    horizontalSwipe = false
                    if (event.x < downX) scrollForward() else scrollBack()
                    return true
                }
                val bounds = android.graphics.Rect()
                val reader = if (webView.visibility == View.VISIBLE) webView else scroll
                reader.getGlobalVisibleRect(bounds)
                if (ready && !moved && event.eventTime - downTime < ViewConfiguration.getLongPressTimeout() &&
                    event.rawX > bounds.left + bounds.width() / 3 && event.rawX < bounds.right - bounds.width() / 3 &&
                    event.rawY > bounds.top + bounds.height() / 3 && event.rawY < bounds.bottom - bounds.height() / 3) {
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel); cancel.recycle()
                    val visibility = if (toolbar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    toolbar.visibility = visibility; bottomBar.visibility = visibility
                    reader.post { updateProgress() }
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun bookmarkPrefs() = getSharedPreferences("novel_bookmarks", MODE_PRIVATE)
    private fun bookmarks(): JSONArray = runCatching { JSONArray(bookmarkPrefs().getString(slug, "[]")) }.getOrElse { JSONArray() }
    private fun addBookmark() {
        if (!ready) return
        val offset = currentOffset()
        val vertical = verticalReading && webView.visibility == View.VISIBLE
        val y = if (vertical) 0 else offset
        val x = if (vertical) offset else 0
        val input = EditText(this).apply { setText("$volumeName · ${seek.progress / 10f}%") }
        AlertDialog.Builder(this).setTitle("新增書籤").setView(input).setNegativeButton("取消", null)
            .setPositiveButton("儲存") { _, _ ->
                val item = JSONObject().put("volumeId", volumeId).put("volumeName", volumeName)
                    .put("y", y).put("x", x).put("xIsChar", vertical).put("name", input.text.toString())
                val items = bookmarks().put(item)
                bookmarkPrefs().edit().putString(slug, items.toString()).apply()
                Toast.makeText(this, "已儲存書籤", Toast.LENGTH_SHORT).show()
            }.show()
    }
    private fun showBookmarks() {
        val items = bookmarks()
        if (items.length() == 0) { Toast.makeText(this, "這本小說尚無書籤", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("${bookName} 書籤")
            .setItems(Array(items.length()) { items.getJSONObject(it).optString("name") }) { _, index ->
                val item = items.getJSONObject(index)
                AlertDialog.Builder(this).setTitle(item.optString("name")).setNegativeButton("取消", null)
                    .setNeutralButton("刪除") { _, _ -> items.remove(index); bookmarkPrefs().edit().putString(slug, items.toString()).apply() }
                    .setPositiveButton("前往") { _, _ ->
                        if (item.getString("volumeId") == volumeId) {
                            val vertical = verticalReading && webView.visibility == View.VISIBLE
                            jumpToOffset(if (vertical) {
                                if (item.optBoolean("xIsChar", false)) item.optInt("x", 0) else 0
                            } else item.optInt("y", 0))
                        } else {
                            startActivity(Intent(this, NovelReaderActivity::class.java).putExtra(EXTRA_SLUG, slug).putExtra(EXTRA_BOOK_NAME, bookName)
                                .putExtra(EXTRA_VOLUME_ID, item.getString("volumeId")).putExtra(EXTRA_VOLUME_NAME, item.optString("volumeName"))
                                .putExtra("bookmark_y", item.optInt("y"))
                                .putExtra("bookmark_char_x", if (item.optBoolean("xIsChar", false)) item.optInt("x", 0) else 0))
                            finish()
                        }
                    }.show()
            }.show()
    }

    override fun onDestroy() { scope.cancel(); webView.destroy(); super.onDestroy() }

    companion object {
        private const val VERTICAL_SIDE_PAD = 16f
        private const val VERTICAL_TOP_PAD = 24f
        const val EXTRA_SLUG = "novel_slug"; const val EXTRA_BOOK_NAME = "novel_book_name"
        const val EXTRA_VOLUME_ID = "novel_volume_id"; const val EXTRA_VOLUME_NAME = "novel_volume_name"
    }
}
