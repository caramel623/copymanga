package top.fumiama.copymangaweb

import android.content.pm.ServiceInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import top.fumiama.copymangaweb.service.DownloadService

@RunWith(AndroidJUnit4::class)
class DownloadServiceTest {
    @Test
    fun onTimeoutInvokesListener() {
        var paused = false
        DownloadService.timeoutListener = { paused = true }
        try {
            DownloadService().onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            assertTrue(paused)
        } finally {
            DownloadService.timeoutListener = null
        }
    }
}
