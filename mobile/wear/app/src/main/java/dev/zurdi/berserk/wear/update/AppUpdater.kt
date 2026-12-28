package dev.zurdi.berserk.wear.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import dev.zurdi.berserk.wear.BuildConfig
import dev.zurdi.berserk.wear.core.AppVersion
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.json.JSONObject

/** La APK del reloj de una release de GitHub */
data class WearRelease(val version: String, val url: String, val sha256: String)

sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val version: String) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    /** el sistema tiene una pantalla delante: los ajustes del permiso o su confirmación */
    data object Asking : UpdateState
    data object Installing : UpdateState
    data class Failed(val version: String) : UpdateState
}

/**
 * La app del reloj se actualiza a sí misma desde la release de GitHub, sin adb.
 *
 * Android solo acepta una APK con nuestra misma firma y, desde la 12, deja que
 * una app se actualice sin confirmar si tiene permiso para instalar. Ese permiso
 * se pide la primera vez, ANTES de descargar: sin él, el instalador aborta el
 * primer intento aunque luego se conceda.
 */
class AppUpdater private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state

    private var release: WearRelease? = null
    private var checking = false

    /** Al abrir la app en reposo; a GitHub se le pregunta como mucho cada [CHECK_EVERY_MS] */
    fun check() {
        if (AppVersion.parse(BuildConfig.VERSION_NAME) == null || checking || release != null) return
        val now = System.currentTimeMillis()
        // si el reloj cambió de hora hacia atrás, el "último" futuro no debe bloquear para siempre
        if (now - prefs.getLong(CHECKED_AT, 0L) in 0L until CHECK_EVERY_MS) return
        checking = true
        scope.launch {
            try {
                val found = latest()
                if (found != null && AppVersion.isNewer(found.version, BuildConfig.VERSION_NAME)) {
                    // sin apuntar la hora: mientras haya una pendiente, se vuelve a ofrecer al abrir
                    release = found
                    _state.value = UpdateState.Available(found.version)
                } else {
                    prefs.edit().putLong(CHECKED_AT, now).apply()
                }
            } catch (e: Exception) {
                Log.i(TAG, "sin poder mirar si hay versión nueva: $e")
            } finally {
                checking = false
            }
        }
    }

    fun install() {
        val target = release ?: return
        if (_state.value !is UpdateState.Available && _state.value !is UpdateState.Failed) return
        _state.value = UpdateState.Downloading(0)
        scope.launch {
            try {
                ensurePermission()
                _state.value = UpdateState.Downloading(0)
                val apk = File(context.cacheDir, "update.apk")
                withWifi { network -> download(network, target, apk) }
                _state.value = UpdateState.Installing
                commit(apk)
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo actualizar", e)
                _state.value = UpdateState.Failed(target.version)
            }
        }
    }

    internal fun onInstallerStatus(status: Int) {
        val target = release ?: return
        _state.value =
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) UpdateState.Asking else UpdateState.Failed(target.version)
    }

    private fun latest(): WearRelease? {
        val connection = open(null, URL(BuildConfig.UPDATE_URL))
        check(connection.responseCode == 200) { "respuesta ${connection.responseCode}" }
        val json = JSONObject(connection.inputStream.use { it.readBytes().decodeToString() })
        val version = json.getString("tag_name").removePrefix("v")
        val assets = json.getJSONArray("assets")
        // la APK la cuelga un job aparte: una release recién creada puede no tenerla aún
        return (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name") == "berserk-wear-v$version.apk" }
            ?.let { WearRelease(version, it.getString("browser_download_url"), it.optString("digest").removePrefix("sha256:")) }
            ?.takeIf { it.sha256.length == 64 }
    }

    private suspend fun ensurePermission() {
        val packages = context.packageManager
        if (packages.canRequestPackageInstalls()) return
        val page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        // un reloj sin esa pantalla: que lo resuelva la confirmación del sistema
        if (page.resolveActivity(packages) == null) return
        _state.value = UpdateState.Asking
        context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val end = SystemClock.elapsedRealtime() + PERMISSION_WAIT_MS
        while (!packages.canRequestPackageInstalls()) {
            check(SystemClock.elapsedRealtime() < end) { "sin permiso para instalar" }
            delay(500)
        }
    }

    private fun download(network: Network?, target: WearRelease, to: File) {
        val connection = open(network, URL(target.url))
        check(connection.responseCode == 200) { "respuesta ${connection.responseCode}" }
        val total = connection.contentLengthLong
        val sum = MessageDigest.getInstance("SHA-256")
        var got = 0L
        connection.inputStream.use { from ->
            to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    sum.update(buffer, 0, n)
                    got += n
                    if (total > 0) _state.value = UpdateState.Downloading((got * 100 / total).toInt())
                }
            }
        }
        val hex = sum.digest().joinToString("") { "%02x".format(it) }
        check(hex == target.sha256) { "la descarga no coincide con la publicada" }
    }

    /** El reloj suele salir por el Bluetooth del móvil, lentísimo para 20 MB: se pide el Wi-Fi, y si no hay, lo que haya */
    private suspend fun withWifi(work: (Network?) -> Unit) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        var callback: ConnectivityManager.NetworkCallback? = null
        try {
            val wifi = suspendCancellableCoroutine { found ->
                callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) { if (found.isActive) found.resume(network) }
                    override fun onUnavailable() { if (found.isActive) found.resume(null) }
                }
                manager.requestNetwork(request, callback, WIFI_WAIT_MS)
            }
            work(wifi)
        } finally {
            callback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
        }
    }

    private fun open(network: Network?, url: URL): HttpURLConnection =
        ((network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "berserk-wear/${BuildConfig.VERSION_NAME}")
        }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // mutable: el sistema mete el resultado en los extras
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val done = PendingIntent.getBroadcast(
                context, 0, Intent(context, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
            session.commit(done.intentSender)
        }
    }

    companion object {
        private const val TAG = "BkWear"
        private const val CHECKED_AT = "checkedAt"
        private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
        private const val WIFI_WAIT_MS = 10_000
        private const val PERMISSION_WAIT_MS = 180_000L

        // guarda el applicationContext, que vive lo que el proceso
        @Volatile private var instance: AppUpdater? = null

        fun get(context: Context): AppUpdater =
            instance ?: synchronized(this) { instance ?: AppUpdater(context.applicationContext).also { instance = it } }
    }
}
