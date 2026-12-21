package top.fumiama.copymangaweb.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Toast
import top.fumiama.copymangaweb.R
import top.fumiama.copymangaweb.databinding.ActivityDlistBinding
import top.fumiama.copymangaweb.handler.DlLHandler
import top.fumiama.copymangaweb.tool.InsetsTools
import java.io.File
import java.util.zip.ZipInputStream

class DlListActivity: Activity() {
    private lateinit var mBinding: ActivityDlistBinding
    private var nullZipDirStr = emptyArray<String>()
    private var handler: DlLHandler? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mBinding = ActivityDlistBinding.inflate(layoutInflater)
        setContentView(mBinding.root)
        InsetsTools.applySafeContentInsets(this, mBinding.root)
        mBinding.myt.ttitle.text = intent.getStringExtra("title")
        handler = DlLHandler(Looper.myLooper()!!, this)
        handler?.obtainMessage(3, currentDir)?.sendToTarget()       //call scanFile
    }

    override fun onDestroy() {
        super.onDestroy()
        handler?.removeCallbacksAndMessages(null)
        handler = null
    }

    fun scanFile(cd: File?){
        val isRoot = cd == getExternalFilesDir("")
        val jsonFile = File(cd, "info.bin")
        if(isRoot || !jsonFile.exists()) cd?.list()?.sortedArrayWith { o1, o2 ->
            if(o1.endsWith(".zip") && o2.endsWith(".zip")) (10000*getFloat(o1) - 10000*getFloat(o2) + 0.5).toInt()
            else o1[0] - o2[0]
        }?.let {
            mBinding.mylv.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, it)
            mBinding.mylv.setOnItemClickListener { _, _, position, _ ->
                val chosenFile = File(cd, it[position])
                val chosenJson = File(chosenFile, "info.bin")
                //Toast.makeText(this, "进入$chosenFile", Toast.LENGTH_SHORT).show()
                when {
                    chosenJson.exists() -> callDownloadActivity(chosenJson)
                    chosenFile.isDirectory -> {
                        currentDir = chosenFile
                        startActivity(
                            Intent(
                                this,
                                DlListActivity::class.java
                            ).putExtra("title", it[position])
                        )
                    }
                    chosenFile.name.endsWith(".zip") -> {
                        Toast.makeText(this, "載入中...", Toast.LENGTH_SHORT).show()
                        ViewMangaActivity.zipFile = chosenFile
                        ViewMangaActivity.titleText = it[position]
                        ViewMangaActivity.zipPosition = position
                        ViewMangaActivity.zipList = it.toList().toTypedArray()
                        ViewMangaActivity.cd = cd
                        startActivity(Intent(this, ViewMangaActivity::class.java))
                    }
                }
            }
            mBinding.mylv.setOnItemLongClickListener { _, _, position, _ ->
                val chosenFile = File(cd, it[position])
                AlertDialog.Builder(this)
                    .setIcon(R.drawable.ic_launcher_foreground).setMessage("在此執行刪除/查錯?")
                    .setTitle("提示")                    .setPositiveButton("刪除"){ _, _ ->
                        Thread {
                            if(chosenFile.exists()) rmrf(chosenFile)
                            runOnUiThread { scanFile(cd) }
                        }.start()
                    }.setNegativeButton(android.R.string.cancel){_, _ ->}
                    .setNeutralButton("查錯"){_, _ -> handler?.obtainMessage(1, chosenFile)?.sendToTarget()}  //call checkDir
                    .show()
                true
            }
        }
    }

    fun rmrf(f: File) {
        if (f.isDirectory) f.listFiles()?.let {
            for (i in it)
                if (i.isDirectory) rmrf(i)
                else i.delete()
        }
        f.delete()
    }

    fun checkDir(f: File){
        Thread {
            nullZipDirStr = emptyArray()
            findNullWebpZipFileInDir(f)
            val found = nullZipDirStr
            runOnUiThread {
                if(found.isNotEmpty()) showErrorZip(found.joinToString("\n"))
                else Toast.makeText(this, "未發現錯誤", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun callDownloadActivity(jsonFile: File){
        val content = jsonFile.readText()
        val name = jsonFile.parentFile?.name?:"Null"
        DlActivity.json = content
        DlActivity.comicName = name
        startActivity(
            Intent(this, DlActivity::class.java)
                .putExtra("callFromDlList", true)
                .putExtra(DlActivity.EXTRA_JSON, content)
                .putExtra(DlActivity.EXTRA_COMIC_NAME, name)
        )
    }

    private fun findNullWebpZipFileInDir(f: File){
        if (f.isDirectory) f.listFiles()?.let {
            for (i in it)
                if (i.isDirectory) findNullWebpZipFileInDir(i)
                else if(!checkZip(i)) nullZipDirStr += i.path.substringAfterLast(getExternalFilesDir("").toString())
        }
    }

    private fun checkZip(f: File): Boolean{
        return try {
            val exist = f.exists()
            if (!exist) true
            else {
                var re = true
                val zip = ZipInputStream(f.inputStream().buffered())
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory){
                        if(zip.read() == -1 && entry.size == 0L){
                            re = false
                            break
                        }
                    }
                    entry = zip.nextEntry
                }
                zip.closeEntry()
                zip.close()
                re
            }
        } catch (e: Exception) {
            runOnUiThread { Toast.makeText(this, "讀取${f.name}錯誤!", Toast.LENGTH_SHORT).show() }
            true
        }
    }

    private fun showErrorZip(msg: CharSequence) = AlertDialog.Builder(this)
        .setIcon(R.drawable.ic_launcher_foreground)
        .setTitle("找到以下錯誤檔案,是否刪除?")
        .setMessage(msg)
        .setPositiveButton(android.R.string.ok){_, _ -> deleteErrorZip()}
        .setNegativeButton(android.R.string.cancel){_, _ ->}
        .show()

    private fun deleteErrorZip(){
        val exf = getExternalFilesDir("")
        for(i in nullZipDirStr){
            val f = File(exf, i)
            if(f.exists()) f.delete()
        }
    }

    private fun getFloat(oldString: String): Float =
        oldString.filter { it.isDigit() }.toFloatOrNull() ?: 0f

    companion object{
        var currentDir: File? = null
    }
}

