package dev.loomwall.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.data.WallpaperRepository
import dev.loomwall.app.model.WallpaperItem
import dev.loomwall.app.net.LanDiscoveryResponder
import dev.loomwall.app.net.LanReceiverServer
import java.util.concurrent.CopyOnWriteArraySet

class LoomWallApp : Application() {

    lateinit var prefs: PrefsStore
        private set
    lateinit var repo: WallpaperRepository
        private set
    lateinit var server: LanReceiverServer
        private set
    private lateinit var discovery: LanDiscoveryResponder

    private val mainHandler = Handler(Looper.getMainLooper())
    private val uiListeners = CopyOnWriteArraySet<UiEventListener>()

    @Volatile
    var serverRunning: Boolean = false
        private set
    @Volatile
    var serverPort: Int = LanReceiverServer.DEFAULT_PORT
        private set
    @Volatile
    var lastServerError: String? = null
        private set

    interface UiEventListener {
        fun onLibraryChanged() {}
        fun onServerStateChanged(running: Boolean, port: Int, error: String?) {}
        fun onTransferProgress(title: String, percent: Int) {}
        fun onTransferFinished(item: WallpaperItem) {}
        fun onTransferError(message: String) {}
    }

    fun addUiListener(l: UiEventListener) = uiListeners.add(l)
    fun removeUiListener(l: UiEventListener) = uiListeners.remove(l)
    fun notifyLibraryChanged() {
        mainHandler.post { uiListeners.forEach { it.onLibraryChanged() } }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsStore(this)
        repo = WallpaperRepository(this)
        Thread({ repo.cleanupOrphanTempFiles() }, "LoomWall-Cleanup").apply {
            isDaemon = true
            start()
        }
        server = LanReceiverServer(this, prefs, repo, object : LanReceiverServer.Listener {
            override fun onServerStateChanged(running: Boolean, port: Int, error: String?) {
                serverRunning = running
                serverPort = port
                lastServerError = error
                mainHandler.post { uiListeners.forEach { it.onServerStateChanged(running, port, error) } }
            }

            override fun onTransferProgress(title: String, percent: Int) {
                mainHandler.post { uiListeners.forEach { it.onTransferProgress(title, percent) } }
            }

            override fun onWallpaperReceived(item: WallpaperItem) {
                mainHandler.post {
                    uiListeners.forEach {
                        it.onLibraryChanged()
                        it.onTransferFinished(item)
                    }
                }
            }

            override fun onTransferError(message: String) {
                mainHandler.post { uiListeners.forEach { it.onTransferError(message) } }
            }
        })
        discovery = LanDiscoveryResponder(this, LanReceiverServer.DEFAULT_PORT)
        server.start()
        discovery.start()
    }
}
