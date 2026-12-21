package top.fumiama.copymangaweb.activity

import android.Manifest
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.lifecycle.Lifecycle
import com.google.gson.Gson
import top.fumiama.copymangaweb.R
import top.fumiama.copymangaweb.activity.MainActivity.Companion.wm
import top.fumiama.copymangaweb.activity.template.ToolsBoxActivity
import top.fumiama.copymangaweb.data.ComicStructure
import top.fumiama.copymangaweb.databinding.ActivityDlBinding
import top.fumiama.copymangaweb.handler.DlHandler
import top.fumiama.copymangaweb.tool.DlRecordStore
import top.fumiama.copymangaweb.tool.InsetsTools
import top.fumiama.copymangaweb.tool.MangaDlTools
import top.fumiama.copymangaweb.tool.MangaDlTools.Companion.wmdlt
import top.fumiama.copymangaweb.tool.SetDraggable
import top.fumiama.copymangaweb.service.DownloadService
import top.fumiama.copymangaweb.view.ChapterToggleButton
import top.fumiama.copymangaweb.view.LazyScrollView
import top.fumiama.copymangaweb.web.JSHidden
import top.fumiama.copymangaweb.web.WebChromeClient
import java.io.File
import java.lang.Thread.sleep
import java.lang.ref.WeakReference

class DlActivity : ToolsBoxActivity() {
    lateinit var mBinding: ActivityDlBinding
    private var tbtncnt = 0
    private var isNewTitle = false
    var haveSElectAll = false
    var checkedChapter = 0
    var dldChapter = 0
    var haveDlStarted = false
    private var btnNumPerRow = 4
    private lateinit var toggleButtonLine: View
    var tbtnlist: Array<ChapterToggleButton> = arrayOf()
    private val handler = DlHandler(this, Looper.myLooper()!!)
    private var btnw = 0
    @Volatile
    private var canDl = false
    @Volatile
    private var downloadWorkerActive = false
    private lateinit var mangaDlTools: MangaDlTools
    val dlRecord by lazy { DlRecordStore(filesDir) }
    private var sweptCheckpoints = false
    var multiSelect = false
    private var currentChapter = ""

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(EXTRA_COMIC_NAME)?.let { comicName = it }
        intent.getStringExtra(EXTRA_JSON)?.let { json = it }
        mBinding = ActivityDlBinding.inflate(layoutInflater)
        setContentView(mBinding.root)
        InsetsTools.applySafeContentInsets(this, mBinding.root)
        wm?.get()?.saveUrlsOnly = true
        mangaDlTools = MangaDlTools(this)
        DownloadService.timeoutListener = { if (canDl) pauseDownload() }
        mBinding.dwh.apply { post {
            settings.userAgentString = getString(R.string.pc_ua)
            webChromeClient = WebChromeClient()
            setWebViewClient("h.js")
            loadJSInterface(JSHidden(WeakReference(this)))
            // 網頁僅用於背景掃描章節圖片網址，不顯示實際網站內容。
            visibility = View.INVISIBLE
        } }
        handler.sendEmptyMessage(-2)        //setLayouts
    }

    override fun onDestroy() {
        wm?.get()?.saveUrlsOnly = false
        canDl = false
        haveDlStarted = false
        wmdlt?.get()?.exit = true
        DownloadService.timeoutListener = null
        DownloadService.stop(this)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (::mangaDlTools.isInitialized && tbtnlist.isNotEmpty()) resumePendingDownloads()
    }

    private fun fillChapters(): Boolean {
        mangaDlTools.allocateChapterUrls(checkedChapter)
        var ok = true
        for (i in tbtnlist) {
            if (i.isChecked && !mangaDlTools.dlChapterUrl(i.url.toString())) ok = false
        }
        return ok && mangaDlTools.waitChapterUrlsReady()
    }

    private fun dlThread(dlMethod: (i: ChapterToggleButton) -> Unit) {
        var initialRemaining = 10_000L
        while (initialRemaining > 0 && canDl) {
            sleep(minOf(250L, initialRemaining))
            initialRemaining -= 250L
        }
        val selected = tbtnlist.filter { it.isChecked }
        for ((selectedIndex, i) in selected.withIndex()) {
            if (i.isChecked) dlMethod(i)
            val pageCount = i.hash?.let { mangaDlTools.getImgsCountByHash(it) } ?: 0
            if (pageCount > 100 && selectedIndex < selected.lastIndex && canDl) {
                var remaining = 30_000L
                while (remaining > 0 && canDl) {
                    mBinding.dldlbar.textView.post { mBinding.dldlbar.textView.text = "章節間隔等待：${((remaining + 999) / 1000)} 秒" }
                    val chunk = minOf(250L, remaining)
                    sleep(chunk)
                    remaining -= chunk
                }
            }
            if (!canDl) {
                checkedChapter -= dldChapter
                dldChapter = 0
                break
            }
        }
        haveDlStarted = false
        if (canDl) canDl = false
        handler.sendEmptyMessage(8)     //set dl card color to blue
        setDownloadUiState()
    }

    @SuppressLint("SetTextI18n")
    fun setLayouts() {
        mBinding.dtitle.ttitle.apply { post { text = comicName } }
        val widthData = toolsBox.calcWidthFromDp(8, 64)
        btnNumPerRow = widthData[0]
        btnw = widthData[1]
        mBinding.dllazys.onScrollListener = object : LazyScrollView.OnScrollListener {
            override fun onBottom() {}
            override fun onScroll() {}
            override fun onTop() {}
        }
        mBinding.dldlbar.cdwn.let { it.post {
            SetDraggable().with(this).onto(it)
        } }
        mBinding.dldlbar.btnDownload.setOnClickListener { toggleDownload() }
        mBinding.dldlbar.btnSelectAll.setOnClickListener { handler.sendEmptyMessage(4) }
        setDownloadUiState()
        mBinding.dtitle.isearch.apply { post {
            setOnClickListener { showMultiSelectInfo() }
        } }
        Thread{ analyzeStructure() }.start()
    }

    fun setDownloadUiState() {
        val bar = mBinding.dldlbar
        bar.cdwn.post {
            bar.btnDownload.text = if (canDl) getString(R.string.dl_btn_download_pause) else getString(R.string.dl_btn_download)
            bar.btnSelectAll.text = if (haveSElectAll) getString(R.string.dl_btn_selectall_clear) else getString(R.string.dl_btn_selectall)
        }
    }

    private fun pauseDownload() {
        canDl = false
        haveDlStarted = false
        mangaDlTools.exit = true
        DownloadService.stop(this)
        setDownloadUiState()
    }

    private fun toggleDownload() {
        if (checkedChapter == 0) return
        mBinding.dldlbar.pdwn.progress = 0
        if (canDl) {
            pauseDownload()
        } else {
            if (downloadWorkerActive) {
                Toast.makeText(this, "下載仍在停止中，請稍後再試", Toast.LENGTH_SHORT).show()
                return
            }
            downloadWorkerActive = true
            mangaDlTools.exit = false
            haveDlStarted = true
            canDl = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATION)
            }
            DownloadService.start(this, "正在下載：$comicName", "準備下載…")
            handler.sendEmptyMessage(9)     //set dl card color to red
            setDownloadUiState()
            Toast.makeText(this, "請耐心等候載入...", Toast.LENGTH_SHORT).show()
            Thread {
                try {
                    if (fillChapters()) {
                        val firstChapter = tbtnlist.firstOrNull { it.isChecked }
                        val imageCount = firstChapter?.hash?.let { mangaDlTools.getImgsCountByHash(it) } ?: 0
                        currentChapter = firstChapter?.textOn?.toString().orEmpty()
                        runOnUiThread { updateProgressBar(0, imageCount) }
                        dlThread { downloadChapterPages(it) }
                    } else {
                        canDl = false
                        haveDlStarted = false
                        handler.sendEmptyMessage(8)     //set dl card color to blue
                        setDownloadUiState()
                        runOnUiThread { Toast.makeText(this, "載入章節失敗，請重試", Toast.LENGTH_SHORT).show() }
                    }
                } finally {
                    if (!isFinishing && !isDestroyed) {
                        canDl = false
                        haveDlStarted = false
                        handler.sendEmptyMessage(8)
                        setDownloadUiState()
                    }
                    DownloadService.stop(this)
                    downloadWorkerActive = false
                }
            }.start()
        }
    }

    private fun showMultiSelectInfo() {
        toolsBox.buildInfo("進入多選模式？", "確定後，長按下載條可選中全部漫畫，而不僅限於未下載者；點擊已下載漫畫可進行選擇。",
            "確定", null, "取消", { multiSelect = true })
    }

    private fun analyzeStructure() {
        ViewMangaActivity.zipList = arrayOf()
        val groups = Gson().fromJson(json?.reader(), Array<ComicStructure>::class.java)
        val mangaHome = File("${getExternalFilesDir("")}/$comicName")
        val jsonFile = File(mangaHome, "info.bin")
        if(!mangaHome.exists()) mangaHome.mkdirs()
        if(!(jsonFile.exists() && intent.getBooleanExtra("callFromDlList", false))) json?.let { jsonFile.writeText(it) }
        // Build all chapter views in one main-thread pass; per-view postings made 100+ chapters ANR.
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            groups?.forEach { group ->
                val tc = layoutInflater.inflate(R.layout.line_caption, mBinding.ldwn, false)
                tc.findViewById<TextView>(R.id.tcptn).text = group.name
                mBinding.ldwn.addView(
                    tc,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
                mBinding.ldwn.addView(
                    layoutInflater.inflate(R.layout.div_h, mBinding.ldwn, false),
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
                isNewTitle = true
                for (chapter in group.chapters) addToggleButton(chapter.name, chapter.url, group.name)
            }
            resumePendingDownloads()
        }
    }

    private fun resumePendingDownloads() {
        if (haveDlStarted || canDl || downloadWorkerActive || tbtnlist.isEmpty()) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        Thread {
            var swept = 0
            if (!sweptCheckpoints) {
                sweptCheckpoints = true
                swept = mangaDlTools.sweepInvalidCheckpoints()
            }
            val hashes = mangaDlTools.pendingHashes(comicName)
            runOnUiThread {
                if (swept > 0) Toast.makeText(this, "已清除 $swept 個異常檔案", Toast.LENGTH_SHORT).show()
                applyPendingDownloads(hashes)
            }
        }.start()
    }

    private fun applyPendingDownloads(hashes: Set<String>) {
        if (haveDlStarted || canDl || downloadWorkerActive) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val pending = tbtnlist.filter { it.hash in hashes }
        if (pending.isEmpty()) return
        pending.forEach { button ->
            button.isChecked = true
            button.setBackgroundResource(R.drawable.toggle_button)
        }
        checkedChapter = pending.size
        dldChapter = 0
        haveDlStarted = true
        canDl = true
        mangaDlTools.exit = false
        DownloadService.start(this, "正在下載：$comicName", "準備下載…")
        handler.sendEmptyMessage(9)
        setDownloadUiState()
        Toast.makeText(this, "發現未完成下載，正在從暫存進度恢復", Toast.LENGTH_LONG).show()
        downloadWorkerActive = true
        Thread {
            try {
                pending.forEach { chapter ->
                    if (!canDl) return@forEach
                    downloadChapterPages(chapter)
                }
            } finally {
                if (!isFinishing && !isDestroyed) {
                    haveDlStarted = false
                    canDl = false
                    handler.sendEmptyMessage(8)
                    setDownloadUiState()
                }
                DownloadService.stop(this)
                downloadWorkerActive = false
            }
        }.start()
    }

    private fun downloadChapterPages(i: ChapterToggleButton) {
        currentChapter = i.textOn.toString()
        mangaDlTools.onDownloadedListener =
            object : MangaDlTools.OnDownloadedListener {
                override fun handleMessage(succeed: Boolean) {
                    handler.obtainMessage(if (succeed) 1 else -1, i.index, 0)
                        .sendToTarget()
                }
                override fun handleMessage(succeed: Boolean, pageNow: Int) {
                    handler.obtainMessage(
                        5,
                        i.index,
                        pageNow,
                        succeed
                    ).sendToTarget()
                }
                override fun handleMessage(pageNow: Int){
                    handler.obtainMessage(
                        10,
                        i.index,
                        pageNow
                    ).sendToTarget()
                }
            }
        i.hash?.let {
            mangaDlTools.dlChapterAndPackIntoZip(
                localChapterZip(i.textOn.toString()),
                it
            )
        }
    }

    @SuppressLint("SetTextI18n")
    fun addToggleButton(title: String, url: String, caption: String) {
        if ((tbtncnt % btnNumPerRow == 0) || isNewTitle) {
            toggleButtonLine = layoutInflater.inflate(R.layout.line_horizonal, mBinding.ldwn, false)
            mBinding.ldwn.addView(toggleButtonLine)
            tbtncnt = 0
            isNewTitle = false
        }
        val tbv = layoutInflater.inflate(R.layout.button_tbutton, toggleButtonLine.findViewById(R.id.ltbtn), false)
        val tbvTbtn = tbv.findViewById<ChapterToggleButton>(R.id.tbtn)?:return
        tbvTbtn.index = tbtnlist.size
        tbtnlist += tbvTbtn
        tbvTbtn.url = url
        tbtncnt++
        val zipPosition = ViewMangaActivity.zipList?.size
        ViewMangaActivity.zipList = ViewMangaActivity.zipList?.plus(localChapterZip(title).name)
        tbvTbtn.textOff = title
        tbvTbtn.textOn = title
        tbvTbtn.text = title
        tbvTbtn.hint = caption
        tbvTbtn.layoutParams.width = btnw
        val zipFile = localChapterZip(title)
        if (dlRecord.contains(comicName, title)) {
            tbvTbtn.setBackgroundResource(R.drawable.rndbg_checked)
            tbvTbtn.isChecked = false
            tbvTbtn.freezesText = true
        }
        (toggleButtonLine as LinearLayout).addView(tbv)
        val downloaded = dlRecord.contains(comicName, title)
        tbvTbtn.setOnClickListener { v ->
            val normalAct = (multiSelect && downloaded) || !downloaded
            val tbtn = v.findViewById<ChapterToggleButton>(R.id.tbtn)?:return@setOnClickListener
            if (zipFile.exists() && !tbtn.isChecked) tbtn.apply { post { setBackgroundResource(R.drawable.rndbg_checked) } }
            else if(normalAct) tbtn.apply { post { setBackgroundResource(R.drawable.toggle_button) } }
            if (normalAct) {
                mBinding.dldlbar.tdwn.apply {
                    if (tbtn.isChecked) post {
                        text = "$dldChapter/${++checkedChapter}"
                    } else post {
                        text = "$dldChapter/${--checkedChapter}"
                    }
                }
            } else if(tbtn.isChecked) {
                tbtn.apply { post {
                    isChecked = false
                    zipPosition?.let { Thread {
                        callVM(title, zipFile, it)
                    }.start() }
                } }
            }
        }
        tbvTbtn.setOnLongClickListener {
            if (zipFile.exists()) {
                toolsBox.buildInfo("確認刪除這些章節?",
                    "該操作將不可撤銷",
                    "確定",
                    null,
                    "取消",
                    {
                        if (checkedChapter == 0) {
                            tbvTbtn.apply { post { isChecked = true } }
                            mBinding.dldlbar.tdwn.apply { post {
                                text = "$dldChapter/${++checkedChapter}"
                            } }
                        }
                        handler.sendEmptyMessage(7)
                    })
            }
            true
        }
    }

    fun deleteChapters() {
        for (i in tbtnlist) {
            if (i.isChecked) {
                val f = localChapterZip(i.textOn.toString())
                if (f.exists()) {
                    deleteChapter(f, i)
                    checkedChapter--
                }
                dlRecord.remove(comicName, i.textOn.toString())
            }
        }
        if (haveSElectAll) haveSElectAll = false
        setDownloadUiState()
        handler.sendEmptyMessage(6)
    }

    private fun callVM(titleText: String, zipFile: File, zipPosition:Int) {
        ViewMangaActivity.titleText = titleText
        ViewMangaActivity.zipFile = zipFile
        //ViewMangaActivity.zipList = zipArrayList
        ViewMangaActivity.zipPosition = zipPosition
        ViewMangaActivity.cd = zipFile.parentFile
        startActivity(Intent(this@DlActivity, ViewMangaActivity::class.java))
    }

    private fun deleteChapter(f: File, v: ToggleButton) {
        f.delete()
        v.apply { post{
            setBackgroundResource(R.drawable.toggle_button)
            isChecked = false
        } }
    }

    private fun localChapterZip(chapter: String): File {
        val name = "$comicName-$chapter".replace(Regex("[\\/:*?\"<>|]"), "_")
        return File(File(getExternalFilesDir(""), comicName), "$name.zip")
    }

    @SuppressLint("SetTextI18n")
    fun updateProgressBar() {
        if (checkedChapter <= 0) return
        mBinding.dldlbar.textView.apply { post {
            text = "當前 ${++dldChapter} 章，本次下載 ${checkedChapter} 章"
        } }
        mBinding.dldlbar.tdwn.apply { post { text = "目前頁面 0/0" } }
        setProgress2(dldChapter * 100 / checkedChapter, 233)
    }

    fun updateProgressBar(pageNow: Int, size: Int) {
        mBinding.dldlbar.tdwn.apply { post { text = "圖片下載 $pageNow/$size" } }
        if (canDl) DownloadService.update(
            this,
            "正在下載：$comicName",
            "${currentChapter.ifBlank { comicName }} 第 $pageNow/$size 頁",
            pageNow,
            size
        )
        if (size <= 0 || checkedChapter <= 0) return
        val delta = 100 / checkedChapter
        val start = dldChapter * delta
        val now = pageNow * delta / size
        setProgress2(start + now, 64)
    }

    fun setProgress2(end: Int, duration: Long) {
        val pdwn = mBinding.dldlbar.pdwn
        ObjectAnimator.ofInt(
            pdwn,
            "progress",
            pdwn.progress,
            end
        ).setDuration(duration).start()
    }

    companion object {
        private const val REQUEST_NOTIFICATION = 100
        const val EXTRA_COMIC_NAME = "dlComicName"
        const val EXTRA_JSON = "dlJson"
        var comicName = "Null"
        var json: String? = null
    }
}
