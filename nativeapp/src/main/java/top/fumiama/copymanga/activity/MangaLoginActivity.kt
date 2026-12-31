package top.fumiama.copymanga.activity

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import top.fumiama.copymanga.databinding.ActivityMangaLoginBinding
import top.fumiama.copymanga.manga.MangaApiClient
import top.fumiama.copymanga.tool.InsetsTools
import top.fumiama.copymanga.tool.LocalCredentialStore

class MangaLoginActivity : Activity() {
    private lateinit var binding: ActivityMangaLoginBinding
    private val api by lazy { MangaApiClient(this) }
    private var loggingIn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMangaLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsTools.applySystemBars(binding.root)
        binding.loginBack.setOnClickListener { finish() }
        LocalCredentialStore(this).load()?.let { (account, password) ->
            binding.loginUsername.setText(account)
            binding.loginPassword.setText(password)
            binding.loginStatus.text = "已載入先前儲存的帳號密碼，可直接登入。"
        }
        binding.loginSubmit.setOnClickListener { login() }
    }

    private fun login() {
        if (loggingIn) return
        val username = binding.loginUsername.text?.toString()?.trim().orEmpty()
        val password = binding.loginPassword.text?.toString().orEmpty()
        if (username.isBlank() || password.isBlank()) {
            binding.loginStatus.text = "請輸入帳號與密碼"
            return
        }
        loggingIn = true
        binding.loginStatus.text = "登入中…"
        binding.loginSubmit.isEnabled = false
        Thread {
            val result = runCatching { api.login(username, password) }
            runOnUiThread {
                loggingIn = false
                binding.loginSubmit.isEnabled = true
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    Toast.makeText(this, "登入成功", Toast.LENGTH_SHORT).show()
                    finish()
                }.onFailure {
                    binding.loginStatus.text = "登入失敗：${it.message ?: "未知錯誤"}"
                }
            }
        }.start()
    }
}
