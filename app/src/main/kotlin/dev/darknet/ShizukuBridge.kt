package dev.darknet

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import dev.darknet.service.PrivilegedService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

enum class ShizukuState {
    NOT_INSTALLED,
    NOT_RUNNING,
    NO_PERMISSION,
    READY
}

object ShizukuBridge {
    private const val EXPECTED_VERSION = 17
    private const val REQ_CODE = 1001

    private val _state = MutableStateFlow(ShizukuState.NOT_RUNNING)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    @Volatile
    private var service: IDarkNetService? = null

    @Volatile
    private var pending: CompletableDeferred<IDarkNetService>? = null

    private val mutex = Mutex()
    private lateinit var appContext: Context

    @Volatile
    private var grantedRecently = false

    @Volatile
    var permissionRequestedAt: Long = 0L

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext.packageName, PrivilegedService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("engine")
            .tag("darknet")
            .debuggable(false)
            .version(EXPECTED_VERSION)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                val iface = IDarkNetService.Stub.asInterface(binder) ?: return
                service = iface
                pending?.complete(iface)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { _, grantResult ->
            if (grantResult != PackageManager.PERMISSION_GRANTED) {
                refresh()
            } else {
                grantedRecently = true
                _state.value = ShizukuState.READY
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!hasPermission() && !ShareService.status.value.isActive && !ShareService.status.value.isBusy) {
                        restartApp()
                    }
                }, 1200L)
            }
        }
        refresh()
    }

    fun hasPermission(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun refresh() {
        val next = if (!Shizuku.pingBinder()) {
            val installed = runCatching {
                appContext.packageManager.getPackageInfo(ShizukuProvider.MANAGER_APPLICATION_ID, 0)
                true
            }.getOrDefault(false)
            if (installed) ShizukuState.NOT_RUNNING else ShizukuState.NOT_INSTALLED
        } else if (Shizuku.isPreV11()) {
            ShizukuState.NOT_RUNNING
        } else if (grantedRecently || hasPermission()) {
            ShizukuState.READY
        } else {
            ShizukuState.NO_PERMISSION
        }
        _state.value = next
    }

    fun requestPermission() {
        refresh()
        if (_state.value != ShizukuState.NO_PERMISSION) return
        permissionRequestedAt = SystemClock.elapsedRealtime()
        runCatching { Shizuku.requestPermission(REQ_CODE) }
    }

    fun onActivityResumed() {
        refresh()
        val reqAt = permissionRequestedAt
        if (reqAt == 0L || _state.value != ShizukuState.NO_PERMISSION) return
        if (SystemClock.elapsedRealtime() - reqAt > 300_000L) {
            permissionRequestedAt = 0L
        } else {
            permissionRequestedAt = 0L
            Handler(Looper.getMainLooper()).postDelayed({
                refresh()
                if (_state.value == ShizukuState.NO_PERMISSION &&
                    !ShareService.status.value.isActive &&
                    !ShareService.status.value.isBusy
                ) {
                    restartApp()
                }
            }, 800L)
        }
    }

    fun restartApp() {
        val launch = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        appContext.startActivity(launch)
        Runtime.getRuntime().exit(0)
    }

    private suspend fun bindOnce(): IDarkNetService? {
        val deferred = CompletableDeferred<IDarkNetService>()
        pending = deferred
        val ok = runCatching {
            Shizuku.bindUserService(userServiceArgs, connection)
        }.isSuccess
        if (!ok) return null
        return withTimeoutOrNull(20_000L) { deferred.await() }
    }

    private suspend fun unbindAndWait() {
        runCatching { Shizuku.unbindUserService(userServiceArgs, connection, true) }
        service = null
        delay(1000L)
    }

    suspend fun requireService(): IDarkNetService {
        service?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }?.let { return it }
        return mutex.withLock {
            service?.takeIf { runCatching { it.asBinder().pingBinder() }.getOrDefault(false) }?.let { return it }
            if (_state.value != ShizukuState.READY) refresh()
            if (_state.value != ShizukuState.READY) {
                throw IllegalStateException("Shizuku no está listo: ábrelo, actívalo y dale permiso a DarkNet.")
            }
            var bound = bindOnce()
            if (bound == null) {
                unbindAndWait()
                bound = bindOnce()
            }
            val current = bound
                ?: throw IllegalStateException("DarkNet no pudo arrancar su servicio en Shizuku. Abre Shizuku, revisa que esté activo y vuelve a intentar.")

            val ver = runCatching { current.version() }.getOrNull()
            if (ver == EXPECTED_VERSION) {
                return current
            }
            runCatching { current.destroy() }
            unbindAndWait()
            bindOnce()
                ?: throw IllegalStateException("DarkNet no pudo arrancar su servicio en Shizuku. Abre Shizuku, revisa que esté activo y vuelve a intentar.")
        }
    }

    suspend fun readLogs(): List<String> = runCatching {
        val raw = requireService().log()
        val arr = org.json.JSONArray(raw)
        List(arr.length()) { idx -> arr.optString(idx) }
    }.getOrElse {
        listOf("No se pudo leer el registro: ${it.message ?: it::class.java.simpleName}")
    }
}
