package top.fumiama.copymangaweb.activity

import android.app.Activity
import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.TextUtils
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
import top.fumiama.copymangaweb.tool.PropertiesTools
import top.fumiama.copymangaweb.tool.NovelTraditional
import java.io.File

private class NovelReaderWebView(context: android.content.Context) : WebView(context) {
    fun horizontalRange(): Int = computeHorizontalScrollRange()
}

class NovelReaderActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var textView: TextView
    private lateinit var webView: NovelReaderWebView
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
    private var verticalInitialized = false
    private var verticalInitAttempts = 0
    private var verticalLastRange = -1
    private var verticalPitch = 0
    private var verticalPageStep = 0
    private var verticalGutterLeft = 0
    private var verticalGutterRight = 0
    private var horizontalSwipe = false
    private var swipeAllowed = false
    private lateinit var readerArea: FrameLayout
    private lateinit var leftGutter: View
    private lateinit var rightGutter: View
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
        progress = ProgressBar(this).apply { isIndeterminate = true }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = android.view.Gravity.CENTER })
        textView = TextView(this).apply { setPadding(42, 32, 42, 72); setTextIsSelectable(true) }
        scroll = ScrollView(this).apply { addView(textView); visibility = View.GONE }
        webView = NovelReaderWebView(this).apply { visibility = View.GONE; settings.javaScriptEnabled = false; settings.builtInZoomControls = true; settings.displayZoomControls = false }
        leftGutter = View(this).apply { visibility = View.GONE }
        rightGutter = View(this).apply { visibility = View.GONE }
        readerArea = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(leftGutter, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.START))
            addView(rightGutter, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.END))
        }
        root.addView(readerArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
                    if (fromUser) { positionLabel.text = "本卷 ${value / 10f}%"; jumpToOffset((maxOffset() * value / 1000f).toInt()) }
                }
                override fun onStopTrackingTouch(bar: SeekBar?) { seeking = false; updateProgress() }
            })
        }
        bottomBar.addView(seek)
        toolbar.visibility = View.GONE; bottomBar.visibility = View.GONE
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateProgress() }
        webView.setOnScrollChangeListener { _, _, _, _, _ -> updateProgress() }
        textView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateProgress() }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                view.post {
                    if (verticalReading) {
                        scheduleVerticalInit()
                    } else {
                        pendingOffset?.let { jumpToOffset(it); pendingOffset = null }
                        updateProgress()
                    }
                }
            }
        }
        setContentView(FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(-1, -1))
            addView(toolbar, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.TOP))
            addView(bottomBar, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        })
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
            InsetsTools.applyReaderContentInsets(this, root, toolbar, bottomBar)
        } else {
            window.decorView.systemUiVisibility = readerBarFlags()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
            InsetsTools.clearReaderContentInsets(this, root, toolbar, bottomBar)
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
        val bookmarkX = intent.getIntExtra("bookmark_x", 0).takeIf { intent.hasExtra("bookmark_x") }
        val chapter = try {
            withContext(Dispatchers.IO) {
                val stored = if (bookmarkY == null || bookmarkX == null) {
                    NovelReadingStore(this@NovelReaderActivity).let {
                        it.awaitPendingWrites()
                        it.find(slug)?.takeIf { record -> record.volumeId == volumeId }
                    }
                } else null
                val savedY = bookmarkY ?: stored?.scrollY ?: 0
                val savedX = bookmarkX ?: stored?.scrollX ?: 0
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
        ready = true; seek.isEnabled = true
        if (isHtml || verticalReading) {
            webView.visibility = View.VISIBLE
            scroll.visibility = View.GONE
            loadedHtml = base to if (isHtml) body else plainToHtml(body)
            pendingOffset = if (verticalReading) savedX else savedY
            loadStyledHtml()
        } else {
            scroll.visibility = View.VISIBLE
            textView.text = body.replace("\r\n", "\n")
            scroll.post { scroll.scrollTo(0, savedY); updateProgress() }
        }
    }

    private fun plainToHtml(text: String): String {
        val body = text.replace("\r\n", "\n").split(Regex("\\n\\s*\\n"))
            .filter { it.isNotBlank() }
            .joinToString("") { paragraph ->
                "<p>" + TextUtils.htmlEncode(paragraph).replace("\n", "<br>") + "</p>"
            }
        return "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\"></head><body>$body</body></html>"
    }

    private fun adjustNumber(key: String, delta: Float, min: Float, max: Float) {
        val fraction = if (maxOffset() > 0) currentOffset().toFloat() / maxOffset() else 0f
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
        leftGutter.setBackgroundColor(background); rightGutter.setBackgroundColor(background)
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
        if (webView.visibility == View.VISIBLE) { pendingOffset = currentOffset(); loadStyledHtml() }
        updateVerticalMetrics()
    }

    private fun updateVerticalMetrics() {
        if (!verticalReading || !::webView.isInitialized || webView.visibility != View.VISIBLE) {
            if (::leftGutter.isInitialized) {
                leftGutter.visibility = View.GONE
                rightGutter.visibility = View.GONE
            }
            return
        }
        val width = webView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val scale = resources.displayMetrics.scaledDensity.takeIf { it > 0.1f }
            ?: webView.scale.takeIf { it > 0.1f } ?: resources.displayMetrics.density
        val font = properties["novelFontSize"].toFloatOrNull() ?: 19f
        val spacing = properties["novelLineSpacing"].toFloatOrNull() ?: 1.5f
        val pitch = (font * spacing * scale).toInt().coerceAtLeast(1)
        val fit = (width / pitch).coerceAtLeast(3)
        val columns = fit - 2
        val contentWidth = columns * pitch
        val right = ((width - contentWidth) / 2).coerceAtLeast(0)
        val left = width - contentWidth - right
        verticalPitch = pitch
        verticalPageStep = contentWidth
        verticalGutterLeft = left
        verticalGutterRight = right
        val leftParams = FrameLayout.LayoutParams((left + 12).coerceAtMost(width), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            gravity = android.view.Gravity.START
        }
        val rightParams = FrameLayout.LayoutParams(right, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            gravity = android.view.Gravity.END
        }
        leftGutter.layoutParams = leftParams
        rightGutter.layoutParams = rightParams
        leftGutter.visibility = View.VISIBLE
        rightGutter.visibility = View.VISIBLE
    }

    private fun loadStyledHtml() {
        val (base, html) = loadedHtml ?: return
        updateVerticalMetrics()
        verticalInitialized = false
        verticalInitAttempts = 0
        verticalLastRange = -1
        val font = properties["novelFontSize"].toFloatOrNull() ?: 19f
        val spacing = properties["novelLineSpacing"].toFloatOrNull() ?: 1.5f
        val (background, foreground) = when (properties["novelTheme"]) {
            "dark" -> "#262626" to "#e8e8e8"
            "black" -> "#000000" to "#d2d2d2"
            else -> "#faf7ee" to "#232323"
        }
        val scale = resources.displayMetrics.scaledDensity.takeIf { it > 0.1f }
            ?: webView.scale.takeIf { it > 0.1f } ?: resources.displayMetrics.density
        val lineHeight = if (verticalReading && verticalPitch > 0) "${verticalPitch / scale}px" else "$spacing"
        val verticalCss = if (verticalReading && verticalPitch > 0) {
            val leftPadding = verticalGutterLeft / scale
            val rightPadding = verticalGutterRight / scale
            "html,body{margin:0;padding:0;height:100%;width:max-content;box-sizing:border-box;}html{writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl;}body{writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl;text-orientation:mixed;padding:32px ${rightPadding}px 32px ${leftPadding}px;}p{margin:0;text-indent:2em;}img{max-height:80vh;max-width:100%;height:auto;}"
        } else ""
        val viewportMeta = if (verticalReading && !html.contains("name=\"viewport\"", true))
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">" else ""
        val style = "<style>html,body{background:$background!important;color:$foreground!important;font-size:${font}px!important;line-height:$lineHeight!important;}img{max-width:100%;height:auto;}a{color:#6fa8dc;}$verticalCss</style>"
        val styled = if (html.contains("</head>", true))
            html.replace(Regex("</head>", RegexOption.IGNORE_CASE), "$viewportMeta$style</head>")
        else viewportMeta + style + html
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
                scrollX = if (vertical) offset else 0
            )
        )
    }

    private fun scheduleVerticalInit() {
        verticalInitialized = false
        verticalInitAttempts = 0
        verticalLastRange = -1
        webView.postDelayed({ tryInitVertical() }, 100)
    }

    private fun tryInitVertical() {
        if (!verticalReading || webView.visibility != View.VISIBLE) return
        val range = webView.horizontalRange()
        val width = webView.width.coerceAtLeast(1)
        if (range <= width) {
            if (++verticalInitAttempts < 50) {
                webView.postDelayed({ tryInitVertical() }, 100)
                return
            }
        } else if (range != verticalLastRange) {
            verticalLastRange = range
            if (++verticalInitAttempts < 50) {
                webView.postDelayed({ tryInitVertical() }, 100)
                return
            }
        }
        verticalInitialized = true
        val pending = pendingOffset ?: 0
        pendingOffset = null
        jumpToOffset(pending)
        updateProgress()
    }

    private fun horizontalMax(): Int =
        (webView.horizontalRange() - webView.width).coerceAtLeast(0)

    private fun maxOffset(): Int = when {
        webView.visibility == View.VISIBLE && verticalReading -> horizontalMax()
        webView.visibility == View.VISIBLE ->
            (webView.contentHeight * webView.scale - webView.height).toInt().coerceAtLeast(0)
        else -> (textView.height - scroll.height).coerceAtLeast(0)
    }

    private fun currentOffset(): Int = when {
        webView.visibility == View.VISIBLE && verticalReading -> {
            if (!verticalInitialized) 0 else {
                val max = horizontalMax()
                (max - webView.scrollX).coerceIn(0, max)
            }
        }
        webView.visibility == View.VISIBLE -> webView.scrollY
        scroll.visibility == View.VISIBLE -> scroll.scrollY
        else -> 0
    }

    private fun jumpToOffset(offset: Int) {
        if (verticalReading && webView.visibility == View.VISIBLE && !verticalInitialized) {
            pendingOffset = offset
            return
        }
        val max = maxOffset()
        val vertical = verticalReading && webView.visibility == View.VISIBLE
        val step = verticalPageStep
        val requested = if (vertical && step > 0) {
            when {
                offset <= 0 -> 0
                offset >= max -> max
                else -> ((offset + step / 2) / step) * step
            }
        } else offset
        val target = requested.coerceIn(0, max)
        if (webView.visibility == View.VISIBLE) {
            if (vertical) webView.scrollTo((max - target).coerceAtLeast(0), 0)
            else webView.scrollTo(0, target)
        } else scroll.scrollTo(0, target)
    }

    private fun pageSize(): Int = when {
        webView.visibility == View.VISIBLE && verticalReading && verticalPageStep > 0 -> verticalPageStep
        webView.visibility == View.VISIBLE -> if (verticalReading) webView.width else webView.height
        else -> scroll.height
    }.coerceAtLeast(1)

    private fun scrollForward() {
        jumpToOffset(currentOffset() + pageSize())
        updateProgress()
    }

    private fun scrollBack() {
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
            val max = maxOffset()
            seek.progress = if (max <= 0) 0 else (currentOffset().toLong() * 1000 / max).toInt().coerceIn(0, 1000)
            positionLabel.text = "本卷 ${seek.progress / 10f}%"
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
                val items = bookmarks().put(JSONObject().put("volumeId", volumeId).put("volumeName", volumeName).put("y", y).put("x", x).put("name", input.text.toString()))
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
                            jumpToOffset(if (vertical) item.optInt("x", 0) else item.optInt("y", 0))
                        } else {
                            startActivity(Intent(this, NovelReaderActivity::class.java).putExtra(EXTRA_SLUG, slug).putExtra(EXTRA_BOOK_NAME, bookName)
                                .putExtra(EXTRA_VOLUME_ID, item.getString("volumeId")).putExtra(EXTRA_VOLUME_NAME, item.optString("volumeName"))
                                .putExtra("bookmark_y", item.optInt("y")).putExtra("bookmark_x", item.optInt("x", 0)))
                            finish()
                        }
                    }.show()
            }.show()
    }

    override fun onDestroy() { scope.cancel(); webView.destroy(); super.onDestroy() }

    companion object {
        const val EXTRA_SLUG = "novel_slug"; const val EXTRA_BOOK_NAME = "novel_book_name"
        const val EXTRA_VOLUME_ID = "novel_volume_id"; const val EXTRA_VOLUME_NAME = "novel_volume_name"
    }
}
