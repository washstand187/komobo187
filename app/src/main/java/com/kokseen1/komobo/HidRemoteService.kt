package com.kokseen1.komobo

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.VolumeProviderCompat
import java.util.concurrent.Executors

class HidRemoteService : Service() {
    enum class Status {
        STARTING,
        NOT_CONNECTED,
        BLUETOOTH_UNAVAILABLE,
        READY,
        REMOTE_UNAVAILABLE,
        CONNECTED,
        CONNECTING,
        DISCONNECTING,
        STOPPED,
        NEEDS_PERMISSION,
        BLUETOOTH_OFF,
        CHOOSE_DEVICE
    }

    companion object {
        const val ACTION_START = "com.kokseen1.komobo.START"
        const val ACTION_STOP = "com.kokseen1.komobo.STOP"
        const val ACTION_SEND_UP = "com.kokseen1.komobo.SEND_UP"
        const val ACTION_SEND_DOWN = "com.kokseen1.komobo.SEND_DOWN"
        const val ACTION_SEND_LEFT = "com.kokseen1.komobo.SEND_LEFT"
        const val ACTION_SEND_RIGHT = "com.kokseen1.komobo.SEND_RIGHT"
        const val ACTION_SEND_ENTER = "com.kokseen1.komobo.SEND_ENTER"
        const val ACTION_SEND_BACK = "com.kokseen1.komobo.SEND_BACK"
        const val ACTION_CONNECT_SELECTED = "com.kokseen1.komobo.CONNECT_SELECTED"
        const val ACTION_VOLUME_UP_MAPPING = "com.kokseen1.komobo.VOLUME_UP_MAPPING"
        const val ACTION_VOLUME_DOWN_MAPPING = "com.kokseen1.komobo.VOLUME_DOWN_MAPPING"

        private const val TAG = "Komobo"
        private const val CHANNEL_ID = "hid_remote"
        private const val NOTIF_ID = 10
        private const val CONNECT_TIMEOUT_MS = 15000L

        @Volatile
        var status: Status = Status.NOT_CONNECTED
            private set
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var hidDevice: BluetoothHidDevice? = null
    private var hostDevice: BluetoothDevice? = null
    private var profileProxyRequested = false
    private var mediaSession: MediaSessionCompat? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var lastKeyboardReport = ByteArray(8)
    @Volatile private var lastConsumerReport = ByteArray(2)
    @Volatile private var pendingRegister = false
    @Volatile private var stopping = false
    @Volatile private var retryPending = false
    @Volatile private var retryCount = 0
    @Volatile private var registerRetries = 0
    @Volatile private var lastConnectAt = 0L
    private val retryDelaysMs = longArrayOf(4000L, 10000L, 20000L, 40000L, 60000L)

    private val retryRunnable = Runnable {
        retryPending = false
        if (stopping || status == Status.CONNECTED) return@Runnable
        if (retryCount >= 3) resetHid() else connectSelectedHost()
    }

    private val watchdogRunnable = Runnable {
        if (!stopping && status == Status.CONNECTING) {
            EventLog.add("Sin respuesta del Kobo tras 15 s")
            setStatus(Status.NOT_CONNECTED)
            scheduleRetry()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                EventLog.add("Pantalla apagada")
                refreshMediaSession()
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            EventLog.add("Bluetooth del teléfono: estado=$state")
            if (state == BluetoothAdapter.STATE_OFF) {
                handler.removeCallbacks(retryRunnable)
                handler.removeCallbacks(watchdogRunnable)
                retryPending = false
                hidDevice = null
                hostDevice = null
                profileProxyRequested = false
                setStatus(Status.BLUETOOTH_OFF)
            } else if (state == BluetoothAdapter.STATE_ON) {
                retryCount = 0
                handler.postDelayed({ if (!stopping) initBluetoothHid() }, 1500L)
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                EventLog.add("Perfil HID disponible")
                hidDevice = proxy as BluetoothHidDevice
                registerHidApp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                EventLog.add("Perfil HID desconectado")
                profileProxyRequested = false
                hidDevice = null
                setStatus(Status.BLUETOOTH_UNAVAILABLE)
            }
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            Log.i(TAG, "HID app registered=$registered plugged=$pluggedDevice")
            EventLog.add("HID registrado=$registered dispositivo=${pluggedDevice?.address}")
            if (registered) {
                pendingRegister = false
                registerRetries = 0
                setStatus(Status.READY)
                pluggedDevice?.let { hostDevice = it }
                connectSelectedHost()
            } else {
                setStatus(Status.REMOTE_UNAVAILABLE)
                if (pendingRegister) {
                    pendingRegister = false
                    registerHidApp()
                } else if (!stopping && registerRetries < 3) {
                    registerRetries++
                    handler.postDelayed({ if (!stopping) registerHidApp() }, 1500L)
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            Log.i(TAG, "HID connection state=$state device=$device")
            EventLog.add("HID conexión estado=$state dispositivo=${device?.address}")
            if (state == BluetoothProfile.STATE_CONNECTED) {
                handler.removeCallbacks(retryRunnable)
                handler.removeCallbacks(watchdogRunnable)
                retryPending = false
                retryCount = 0
                hostDevice = device
                setStatus(
                    Status.CONNECTED,
                    device?.let(::safeName) ?: Texts.tr(this@HidRemoteService, "desconocido", "unknown")
                )
            } else if (state == BluetoothProfile.STATE_DISCONNECTED && device == hostDevice) {
                hostDevice = null
                setStatus(Status.NOT_CONNECTED)
                if (!stopping) scheduleRetry()
            } else if (state == BluetoothProfile.STATE_CONNECTING) {
                setStatus(Status.CONNECTING)
            } else if (state == BluetoothProfile.STATE_DISCONNECTING) {
                setStatus(Status.DISCONNECTING)
            }
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            val report = when (id.toInt()) {
                HidReports.REPORT_ID_KEYBOARD -> lastKeyboardReport
                HidReports.REPORT_ID_CONSUMER -> lastConsumerReport
                else -> null
            }
            Log.i(TAG, "HID get report type=$type id=$id size=$bufferSize")
            if (device != null && report != null && hasBtConnectPermission()) {
                hidDevice?.replyReport(device, type, id, report.copyOf(minOf(report.size, bufferSize)))
            } else if (device != null && hasBtConnectPermission()) {
                hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
            }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            Log.i(TAG, "HID set report type=$type id=$id bytes=${data?.size ?: 0}")
        }

        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
            Log.i(TAG, "HID set protocol=$protocol device=$device")
        }
    }

    override fun onCreate() {
        super.onCreate()
        stopping = false
        status = Status.STARTING
        EventLog.add("Servicio creado")
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification(Texts.statusText(this, Status.STARTING)))
        acquireWakeLock()
        startMediaSessionVolumeTrap()
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        registerReceiver(bluetoothReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        initBluetoothHid()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                initBluetoothHid()
                refreshMediaSession()
                if (hidDevice != null) {
                    when (status) {
                        Status.CONNECTED, Status.CONNECTING -> {}
                        Status.REMOTE_UNAVAILABLE -> resetHid()
                        else -> {
                            retryCount = 0
                            connectSelectedHost()
                        }
                    }
                }
            }
            ACTION_CONNECT_SELECTED -> {
                EventLog.add("Reconectar pedido por el usuario")
                retryCount = 0
                refreshMediaSession()
                resetHid()
            }
            ACTION_SEND_UP -> sendCommand(RemoteCommand.DPAD_UP)
            ACTION_SEND_DOWN -> sendCommand(RemoteCommand.DPAD_DOWN)
            ACTION_SEND_LEFT -> sendCommand(RemoteCommand.DPAD_LEFT)
            ACTION_SEND_RIGHT -> sendCommand(RemoteCommand.DPAD_RIGHT)
            ACTION_SEND_ENTER -> sendCommand(RemoteCommand.ENTER)
            ACTION_SEND_BACK -> sendCommand(RemoteCommand.BACK)
            ACTION_VOLUME_UP_MAPPING -> sendCommand(Prefs.volumeUpCommand(this))
            ACTION_VOLUME_DOWN_MAPPING -> sendCommand(Prefs.volumeDownCommand(this))
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        EventLog.add("Servicio detenido")
        status = Status.STOPPED
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(bluetoothReceiver) }
        mediaSession?.isActive = false
        mediaSession?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        if (hasBtConnectPermission()) {
            hostDevice?.let { host -> runCatching { hidDevice?.disconnect(host) } }
        }
        runCatching { hidDevice?.unregisterApp() }
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        runCatching { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice) }
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun setStatus(newStatus: Status, detail: String? = null) {
        status = newStatus
        EventLog.add("Estado: $newStatus" + (if (detail != null) " ($detail)" else ""))
        val text = Texts.statusText(this, newStatus) + (if (detail != null) ": $detail" else "")
        runCatching { startForeground(NOTIF_ID, buildNotification(text)) }
            .onFailure { Log.e(TAG, "No se pudo actualizar la notificación", it) }
    }

    private fun initBluetoothHid() {
        if (hidDevice != null || profileProxyRequested) return
        if (!hasBtConnectPermission()) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT")
            setStatus(Status.NEEDS_PERMISSION)
            return
        }
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return
        if (!adapter.isEnabled) {
            setStatus(Status.BLUETOOTH_OFF)
            return
        }
        profileProxyRequested = adapter.getProfileProxy(this, profileListener, BluetoothProfile.HID_DEVICE)
        EventLog.add("Perfil HID solicitado=$profileProxyRequested")
    }

    private fun registerHidApp() {
        if (!hasBtConnectPermission()) return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Komobo",
            "Bluetooth HID remote with shortcuts and volume-key mappings",
            "Local PoC",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            HidReports.descriptor()
        )
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800,
            9,
            0,
            11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        val sent = hidDevice?.registerApp(sdp, null, qos, executor, hidCallback)
        EventLog.add("registerApp enviado=$sent")
    }

    private fun resetHid() {
        if (!hasBtConnectPermission()) return
        val hid = hidDevice
        if (hid == null) {
            EventLog.add("Reinicio: sin perfil HID, se solicita de nuevo")
            initBluetoothHid()
            return
        }
        EventLog.add("Reinicio del registro HID")
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(watchdogRunnable)
        retryPending = false
        lastConnectAt = 0L
        pendingRegister = true
        val oldHost = hostDevice
        hostDevice = null
        oldHost?.let { host -> runCatching { hid.disconnect(host) } }
        val sent = runCatching { hid.unregisterApp() }.getOrDefault(false)
        if (!sent) {
            pendingRegister = false
            registerHidApp()
        } else {
            handler.postDelayed({
                if (pendingRegister && !stopping) {
                    pendingRegister = false
                    EventLog.add("Sin confirmación de baja; se registra de nuevo")
                    registerHidApp()
                }
            }, 3000L)
        }
    }

    private fun scheduleRetry() {
        if (stopping || retryPending) return
        if (retryCount >= retryDelaysMs.size) {
            EventLog.add("Reintentos agotados; usa Reconectar")
            return
        }
        val delay = retryDelaysMs[retryCount]
        retryCount++
        retryPending = true
        EventLog.add("Reintento $retryCount en ${delay / 1000} s")
        handler.postDelayed(retryRunnable, delay)
    }

    private fun connectSelectedHost() {
        if (!hasBtConnectPermission()) return
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter?.isEnabled != true) {
            setStatus(Status.BLUETOOTH_OFF)
            return
        }
        if (hidDevice == null) {
            initBluetoothHid()
            setStatus(Status.STARTING)
            return
        }
        val host = selectedHost()
        if (host == null) {
            setStatus(Status.CHOOSE_DEVICE)
            return
        }
        hostDevice = host
        val hid = hidDevice
        val state = runCatching { hid?.getConnectionState(host) }.getOrNull()
        EventLog.add("Estado HID actual=$state con ${safeName(host)}")
        if (state == BluetoothProfile.STATE_CONNECTED) {
            setStatus(Status.CONNECTED, safeName(host))
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastConnectAt < 1500L) {
            EventLog.add("connect() omitido: intento reciente")
            return
        }
        lastConnectAt = now
        setStatus(Status.CONNECTING, safeName(host))
        val sent = runCatching { hid?.connect(host) }.getOrNull()
        EventLog.add("connect() enviado=$sent")
        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, CONNECT_TIMEOUT_MS)
        if (sent != true) scheduleRetry()
    }

    private fun rememberReport(report: HidReports.Report, data: ByteArray) {
        if (report.reportId == HidReports.REPORT_ID_KEYBOARD) lastKeyboardReport = data
        else lastConsumerReport = data
    }

    private fun sendCommand(command: RemoteCommand) {
        val host = hostDevice ?: selectedHost()
        val hid = hidDevice
        if (hid == null || host == null || !hasBtConnectPermission()) {
            Log.w(TAG, "No se puede enviar ${command.label}. hid=$hid host=$host permiso=${hasBtConnectPermission()}")
            EventLog.add("No se puede enviar ${command.label}: hid=${hid != null} host=${host != null} permiso=${hasBtConnectPermission()}")
            return
        }
        hostDevice = host
        val report = HidReports.reportFor(command)
        executor.execute {
            var pressed = false
            try {
                rememberReport(report, report.press)
                pressed = hid.sendReport(host, report.reportId, report.press)
                Log.i(TAG, "Pulsada ${command.label} en ${safeName(host)} ok=$pressed")
                Thread.sleep(35)
            } catch (e: Exception) {
                Log.e(TAG, "Falló al pulsar ${command.label}", e)
                EventLog.add("Error al pulsar ${command.label}: ${e.javaClass.simpleName}")
            } finally {
                rememberReport(report, report.release)
                val released = runCatching { hid.sendReport(host, report.reportId, report.release) }.getOrDefault(false)
                Log.i(TAG, "Soltada ${command.label} ok=$released")
                EventLog.add("Enviada ${command.label}: pulsar=$pressed soltar=$released")
            }
        }
    }

    private fun selectedHost(): BluetoothDevice? {
        if (!hasBtConnectPermission()) return null
        val address = Prefs.hostAddress(this) ?: return null
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return null
        return runCatching { adapter.getRemoteDevice(address) }.getOrNull()
    }

    private fun startMediaSessionVolumeTrap() {
        val session = MediaSessionCompat(this, "Komobo")
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1f)
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE)
                .build()
        )
        val provider = object : VolumeProviderCompat(VolumeProviderCompat.VOLUME_CONTROL_RELATIVE, 100, 50) {
            override fun onAdjustVolume(direction: Int) {
                EventLog.add("Botón de volumen: dirección=$direction")
                when {
                    direction > 0 -> sendCommand(Prefs.volumeUpCommand(this@HidRemoteService))
                    direction < 0 -> sendCommand(Prefs.volumeDownCommand(this@HidRemoteService))
                }
                currentVolume = 50
            }
        }
        session.setPlaybackToRemote(provider)
        session.isActive = true
        mediaSession = session
    }

    private fun refreshMediaSession() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        startMediaSessionVolumeTrap()
        EventLog.add("Sesión de volumen renovada")
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Komobo:service").apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 1000L)
        }
    }

    private fun hasBtConnectPermission(): Boolean = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun buildNotification(text: String): Notification {
        fun serviceIntent(action: String, requestCode: Int) = PendingIntent.getService(
            this, requestCode, Intent(this, HidRemoteService::class.java).setAction(action), pendingFlags()
        )
        val openIntent = PendingIntent.getActivity(
            this,
            99,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            pendingFlags()
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Komobo")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, Texts.tr(this, "Anterior", "Previous"), serviceIntent(ACTION_SEND_UP, 1))
            .addAction(0, Texts.tr(this, "Siguiente", "Next"), serviceIntent(ACTION_SEND_DOWN, 2))
            .addAction(0, Texts.tr(this, "Desconectar", "Disconnect"), serviceIntent(ACTION_STOP, 3))
            .build()
    }

    private fun pendingFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                Texts.tr(this, "Control Komobo", "Komobo remote"),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun safeName(device: BluetoothDevice): String = if (hasBtConnectPermission()) {
        runCatching { device.name ?: device.address }.getOrDefault(device.address)
    } else Texts.tr(this, "Dispositivo Bluetooth", "Bluetooth device")
}
