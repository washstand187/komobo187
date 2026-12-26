package com.kokseen1.komobo

import android.Manifest
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {
    private var dark = false

    private val bgColor: String
        get() = if (dark) "#000000" else "#F4F1E8"
    private val fgColor: String
        get() = if (dark) "#FFFFFF" else "#000000"
    private val lineColor: String
        get() = if (dark) "#555555" else "#000000"
    private val dotHex: String
        get() = if (dark) "#F4F1E8" else "#000000"

    private val komoboTypeface: Typeface by lazy { notoSerif(italic = true) }
    private val titleTypeface: Typeface by lazy { notoSerif(italic = false) }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var deviceText: TextView
    private lateinit var connectButton: FrameLayout
    private var dotConnected: Boolean? = null
    private var connectShowsDisconnect: Boolean? = null
    private var bluetoothEnableRequestInFlight = false
    private var bluetoothEnablePromptAttempted = false
    private var connectAfterBluetoothEnabled = false

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        bluetoothEnableRequestInFlight = false
        if (isBluetoothEnabled()) {
            if (connectAfterBluetoothEnabled) send(HidRemoteService.ACTION_CONNECT_SELECTED)
            else send(HidRemoteService.ACTION_START)
        }
        connectAfterBluetoothEnabled = false
        updateConnectionCard()
    }

    private val statusUpdater = object : Runnable {
        override fun run() {
            updateConnectionCard()
            handler.postDelayed(this, 750)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = Prefs.darkMode(this)
        requestRuntimePermissions()
        setContentView(buildUi())
        applySystemBars()
    }

    override fun onResume() {
        super.onResume()
        if (requestBluetoothEnableIfNeeded()) send(HidRemoteService.ACTION_START)
        updateConnectionCard()
        handler.post(statusUpdater)
    }

    override fun onPause() {
        handler.removeCallbacks(statusUpdater)
        super.onPause()
    }

    private fun applySystemBars() {
        window.setBackgroundDrawable(ColorDrawable(color(bgColor)))
        window.statusBarColor = color(bgColor)
        window.navigationBarColor = color(bgColor)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    private fun notoSerif(italic: Boolean): Typeface {
        val file = if (italic) "fonts/NotoSerif-SemiBoldItalic.ttf" else "fonts/NotoSerif-SemiBold.ttf"
        return runCatching { Typeface.createFromAsset(assets, file) }
            .getOrElse { Typeface.create("serif", if (italic) Typeface.BOLD_ITALIC else Typeface.BOLD) }
    }

    private fun buildUi(): View {
        val metrics = resources.displayMetrics
        val screenHeightDp = metrics.heightPixels / metrics.density
        val nextHeightDp = (screenHeightDp - 520f).coerceIn(150f, 300f).toInt()

        val page = vertical().apply {
            setPadding(dp(24), dp(16), dp(24), dp(24))
            setBackgroundColor(color(bgColor))
        }

        page.addView(horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16))
            addView(TextView(this@MainActivity).apply {
                text = "komobo"
                textSize = 26f
                setTextColor(color(fgColor))
                typeface = komoboTypeface
            })
            addView(View(this@MainActivity).apply {
                setBackgroundColor(color(lineColor))
            }, LinearLayout.LayoutParams(dp(1), dp(40)).apply {
                leftMargin = dp(14)
                rightMargin = dp(14)
            })
            addView(horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                statusDot = View(this@MainActivity).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                addView(statusDot, LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                    rightMargin = dp(10)
                })
                addView(vertical().apply {
                    statusText = label(Texts.statusText(this@MainActivity, HidRemoteService.status), 14f, bold = true)
                    deviceText = label(tr("Ningún dispositivo elegido", "No device selected"), 12f)
                    addView(statusText)
                    addView(deviceText)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            connectButton = iconButton(IconShape.RELOAD, tr("Reconectar", "Reconnect"), 24) {
                onConnectButtonClick()
            }
            addView(connectButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        })
        page.addView(divider())

        page.addView(horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(tr("Pasapáginas", "Page turner"), 34f, bold = true).apply {
                typeface = titleTypeface
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                iconButton(IconShape.GEAR, tr("Ajustes", "Settings"), 16) { showSettings() },
                LinearLayout.LayoutParams(dp(48), dp(48))
            )
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })
        page.addView(label(tr("CONTROL REMOTO BLUETOOTH", "BLUETOOTH PAGE REMOTE"), 11f, bold = true).apply {
            letterSpacing = .08f
            setPadding(0, dp(4), 0, dp(16))
        })

        page.addView(nextButton(nextHeightDp), matchHeight(dp(nextHeightDp)))
        page.addView(previousButton(), matchHeight(dp(80)).apply { topMargin = dp(14) })
        page.addView(lockButton(), matchHeight(dp(56)).apply { topMargin = dp(12) })
        page.addView(themeSwitch(), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(16)
        })

        page.addView(divider().apply {
            layoutParams = matchHeight(dp(1)).apply { topMargin = dp(20) }
        })
        page.addView(label(tr("Los botones de volumen pasan página con la pantalla apagada.", "The volume buttons turn pages with the screen off."), 13f).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.ITALIC)
            setPadding(dp(8), dp(12), dp(8), 0)
        })

        return ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(color(bgColor))
            addView(page)
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
    }

    private fun nextButton(heightDp: Int): View = vertical().apply {
        val filled = !dark
        val contentColor = if (filled) "#FFFFFF" else fgColor
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = tr("Página siguiente", "Next page")
        background = if (filled) rounded("#000000", 28) else ring(28, 2)
        val iconSize = (heightDp * .3f).toInt().coerceIn(40, 72)
        addView(iconView(IconShape.ARROW_RIGHT, contentColor), LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)))
        addView(label(tr("Siguiente", "Next"), 22f, bold = true).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(color(contentColor))
            setPadding(0, dp(8), 0, 0)
        })
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            send(HidRemoteService.ACTION_SEND_DOWN)
        }
    }

    private fun previousButton(): View = vertical().apply {
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = tr("Página anterior", "Previous page")
        background = ring(40, 2)
        addView(iconView(IconShape.ARROW_LEFT, fgColor), LinearLayout.LayoutParams(dp(30), dp(30)))
        addView(label(tr("Anterior", "Previous"), 17f, bold = true).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD)
        })
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            send(HidRemoteService.ACTION_SEND_UP)
        }
    }

    private fun lockButton(): View = horizontal().apply {
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = tr("Bloquear o desbloquear el Kobo", "Lock or unlock the Kobo")
        background = ring(28, 2)
        setPadding(dp(20), 0, dp(20), 0)
        addView(iconView(IconShape.LOCK_CLOSED, fgColor), LinearLayout.LayoutParams(dp(24), dp(24)).apply {
            rightMargin = dp(10)
        })
        addView(label(tr("Bloquear / desbloquear Kobo", "Lock / unlock Kobo"), 16f, bold = true).apply {
            typeface = Typeface.create("serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
        })
        setOnClickListener { send(HidRemoteService.ACTION_SEND_BACK) }
    }

    private fun themeSwitch(): View = horizontal().apply {
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = if (dark) tr("Cambiar a modo día", "Switch to day mode") else tr("Cambiar a modo noche", "Switch to night mode")
        background = ring(28, 2)
        addView(themeSegment(IconShape.SUN, !dark), LinearLayout.LayoutParams(dp(56), dp(40)).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        addView(themeSegment(IconShape.MOON, dark), LinearLayout.LayoutParams(dp(56), dp(40)).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        setOnClickListener {
            Prefs.setDarkMode(this@MainActivity, !dark)
            this@MainActivity.recreate()
        }
    }

    private fun themeSegment(icon: IconShape, selected: Boolean): View = FrameLayout(this).apply {
        val filled = selected && !dark
        background = when {
            filled -> rounded(fgColor, 20)
            selected -> ring(20, 2)
            else -> null
        }
        addView(
            iconView(icon, if (filled) bgColor else fgColor),
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        )
    }

    private fun iconButton(icon: IconShape, description: String, radiusDp: Int, action: () -> Unit): FrameLayout =
        FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            contentDescription = description
            background = ring(radiusDp, 2)
            addView(iconView(icon, fgColor), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { action() }
        }

    private fun iconView(icon: IconShape, hex: String) = IconView(this, icon, color(hex)).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun dotDrawable(connected: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        if (connected) {
            setColor(color(dotHex))
        } else {
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), color(dotHex))
        }
    }

    private fun showSettings() {
        val dialog = Dialog(this)
        val languageTitle = tr("Idioma", "Language")
        val currentLanguageName = if (isEnglish()) "English" else "Español"
        val address = Prefs.hostAddress(this)
        val deviceName = selectedDeviceName(address)
            ?: if (address == null) tr("Sin elegir", "Not selected") else address
        val content = vertical().apply {
            setPadding(dp(22), dp(20), dp(22), dp(24))
            background = outlined(bgColor, lineColor, 1, 28)
            addView(horizontal().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(tr("Ajustes", "Settings"), 32f, bold = true).apply {
                    typeface = titleTypeface
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    actionButton(tr("Listo", "Done"), secondary = true) { dialog.dismiss() },
                    LinearLayout.LayoutParams(dp(96), dp(48))
                )
            })
            addView(divider().apply {
                layoutParams = matchHeight(dp(1)).apply { topMargin = dp(12); bottomMargin = dp(18) }
            })
            addView(sectionLabel(tr("Conexión", "Connection")))
            addView(horizontal().apply {
                addView(deviceTile(deviceName) { showDevicePicker() }, LinearLayout.LayoutParams(0, dp(132), 1f).apply {
                    rightMargin = dp(6)
                })
                addView(bluetoothTile {
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }, LinearLayout.LayoutParams(0, dp(132), 1f).apply {
                    leftMargin = dp(6)
                })
            })
            addView(divider().apply {
                layoutParams = matchHeight(dp(1)).apply { topMargin = dp(22); bottomMargin = dp(18) }
            })
            addView(sectionLabel(tr("Apariencia", "Appearance")))
            addView(actionButton("$languageTitle: $currentLanguageName  ▾", secondary = true) {
                showChoiceDialog(
                    title = languageTitle,
                    choices = listOf("Español", "English"),
                    selectedIndex = if (isEnglish()) 1 else 0
                ) { index ->
                    Prefs.setLanguage(this@MainActivity, if (index == 1) Prefs.LANG_EN else Prefs.LANG_ES)
                    dialog.dismiss()
                    this@MainActivity.recreate()
                }
            }.apply { layoutParams = matchHeight(dp(52)) })
            addView(divider().apply {
                layoutParams = matchHeight(dp(1)).apply { topMargin = dp(22); bottomMargin = dp(18) }
            })
            addView(sectionLabel(tr("Acción de los botones de volumen", "Volume button actions")))
            addView(mappingSpinner(tr("Subir volumen", "Volume up"), true))
            addView(mappingSpinner(tr("Bajar volumen", "Volume down"), false))
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            addView(content)
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * .92f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun deviceTile(deviceName: String, action: () -> Unit): View = vertical().apply {
        val filled = !dark
        val contentColor = if (filled) "#FFFFFF" else fgColor
        isClickable = true
        isFocusable = true
        contentDescription = tr("Cambiar dispositivo", "Change device") + ". " + deviceName
        background = if (filled) rounded("#000000", 28) else ring(28, 2)
        setPadding(dp(18), dp(16), dp(14), dp(16))
        addView(iconView(IconShape.PHONE, contentColor), LinearLayout.LayoutParams(dp(30), dp(30)))
        addView(View(this@MainActivity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(label(tr("Cambiar dispositivo", "Change device"), 16f, bold = true).apply {
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(color(contentColor))
        })
        addView(label(deviceName, 14f).apply {
            typeface = Typeface.create("serif", Typeface.ITALIC)
            setTextColor(color(contentColor))
        })
        setOnClickListener { action() }
    }

    private fun bluetoothTile(action: () -> Unit): View = vertical().apply {
        isClickable = true
        isFocusable = true
        contentDescription = tr("Ajustes de Bluetooth", "Bluetooth settings")
        background = outlined(if (dark) "#000000" else "#EBE5D5", fgColor, 2, 28)
        setPadding(dp(18), dp(16), dp(14), dp(16))
        addView(iconView(IconShape.BLUETOOTH, fgColor), LinearLayout.LayoutParams(dp(30), dp(30)))
        addView(View(this@MainActivity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(label(tr("Ajustes de Bluetooth", "Bluetooth settings"), 16f, bold = true).apply {
            typeface = Typeface.create("serif", Typeface.BOLD)
        })
        setOnClickListener { action() }
    }

    private fun onConnectButtonClick() {
        if (HidRemoteService.status == HidRemoteService.Status.CONNECTED) {
            confirmStopRemote()
        } else if (requestBluetoothEnableIfNeeded(connectAfterEnable = true, allowRepeat = true)) {
            send(HidRemoteService.ACTION_CONNECT_SELECTED)
        }
    }

    private fun confirmStopRemote() {
        showConfirmationDialog(
            title = tr("¿Desconectar el control?", "Disconnect the remote?"),
            message = tr(
                "Los botones de página y de volumen dejarán de funcionar hasta que vuelvas a conectar.",
                "The page and volume buttons will stop working until you reconnect."
            ),
            confirmLabel = tr("Desconectar", "Disconnect")
        ) {
            send(HidRemoteService.ACTION_STOP)
        }
    }

    private fun mappingSpinner(label: String, isUp: Boolean): View = vertical().apply {
        addView(label(label, 13f, bold = true).apply { setPadding(dp(2), dp(7), 0, dp(4)) })
        val commands = listOf(RemoteCommand.DPAD_UP, RemoteCommand.DPAD_DOWN, RemoteCommand.ENTER, RemoteCommand.BACK)
        val selected = if (isUp) Prefs.volumeUpCommand(this@MainActivity) else Prefs.volumeDownCommand(this@MainActivity)
        lateinit var pickerButton: Button
        pickerButton = actionButton("${friendlyCommand(selected)}  ▾", secondary = true) {
            val selectedCommand = if (isUp) Prefs.volumeUpCommand(this@MainActivity)
            else Prefs.volumeDownCommand(this@MainActivity)
            showChoiceDialog(
                title = tr("Acción: $label", "Action: $label"),
                choices = commands.map(::friendlyCommand),
                selectedIndex = commands.indexOf(selectedCommand)
            ) { index ->
                val command = commands[index]
                if (isUp) Prefs.setVolumeUpCommand(this@MainActivity, command)
                else Prefs.setVolumeDownCommand(this@MainActivity, command)
                pickerButton.text = "${friendlyCommand(command)}  ▾"
            }
        }
        addView(pickerButton, matchHeight(dp(52)))
    }

    private fun showDevicePicker() {
        if (!hasBtConnectPermission()) {
            requestRuntimePermissions()
            return
        }
        if (!requestBluetoothEnableIfNeeded(allowRepeat = true)) return
        val devices = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bondedDevices
            ?.sortedBy { safeName(it) }.orEmpty()
        if (devices.isEmpty()) {
            showConfirmationDialog(
                title = tr("No hay dispositivos emparejados", "No paired devices"),
                message = tr(
                    "Empareja tu lector en los ajustes de Bluetooth de Android y vuelve a Komobo.",
                    "Pair your e-reader in Android Bluetooth settings, then return to Komobo."
                ),
                confirmLabel = tr("Ajustes de Bluetooth", "Bluetooth settings")
            ) {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
            return
        }
        val selectedAddress = Prefs.hostAddress(this)
        showChoiceDialog(
            title = tr("Cambiar dispositivo", "Change device"),
            choices = devices.map(::safeName),
            selectedIndex = devices.indexOfFirst { it.address == selectedAddress }
        ) { index ->
            Prefs.setHostAddress(this, devices[index].address)
            updateConnectionCard()
            send(HidRemoteService.ACTION_CONNECT_SELECTED)
        }
    }

    private fun showChoiceDialog(
        title: String,
        choices: List<String>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        val dialog = Dialog(this)
        val content = dialogContent(dialog, title)
        choices.forEachIndexed { index, choice ->
            val selected = index == selectedIndex
            content.addView(actionButton(if (selected) "✓  $choice" else choice, secondary = !selected) {
                dialog.dismiss()
                onSelected(index)
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(18), 0, dp(14), 0)
                layoutParams = matchHeight(dp(52)).apply { topMargin = dp(8) }
            })
        }
        showKomoboDialog(dialog, content)
    }

    private fun showConfirmationDialog(
        title: String,
        message: String,
        confirmLabel: String,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(this)
        val content = dialogContent(dialog, title, showClose = false).apply {
            addView(label(message, 15f).apply {
                setTextColor(color(fgColor))
                setPadding(dp(2), dp(16), dp(2), dp(20))
            })
            addView(horizontal().apply {
                addView(actionButton(tr("Cancelar", "Cancel"), secondary = true) { dialog.dismiss() }, weighted(1f, dp(50)).apply {
                    rightMargin = dp(5)
                })
                addView(actionButton(confirmLabel) {
                    dialog.dismiss()
                    onConfirm()
                }, weighted(1f, dp(50)).apply {
                    leftMargin = dp(5)
                })
            })
        }
        showKomoboDialog(dialog, content)
    }

    private fun dialogContent(dialog: Dialog, title: String, showClose: Boolean = true): LinearLayout = vertical().apply {
        setPadding(dp(22), dp(20), dp(22), dp(22))
        background = outlined(bgColor, lineColor, 1, 28)
        addView(horizontal().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(title, 21f, bold = true).apply {
                typeface = Typeface.create("serif", Typeface.BOLD)
                maxLines = 2
                setPadding(0, dp(6), dp(10), dp(6))
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (showClose) {
                addView(
                    actionButton(tr("Cerrar", "Close"), secondary = true) { dialog.dismiss() },
                    LinearLayout.LayoutParams(dp(86), dp(48))
                )
            }
        })
        addView(divider().apply {
            layoutParams = matchHeight(dp(1)).apply { bottomMargin = dp(4) }
        })
    }

    private fun showKomoboDialog(dialog: Dialog, content: View) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            addView(content)
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * .92f).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun updateConnectionCard() {
        if (!::statusText.isInitialized) return
        val status = HidRemoteService.status
        val connected = status == HidRemoteService.Status.CONNECTED
        statusText.text = Texts.statusText(this, status)
        if (dotConnected != connected) {
            dotConnected = connected
            statusDot.background = dotDrawable(connected)
        }
        if (connectShowsDisconnect != connected) {
            connectShowsDisconnect = connected
            connectButton.removeAllViews()
            connectButton.addView(
                iconView(if (connected) IconShape.POWER else IconShape.RELOAD, fgColor),
                FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            )
            connectButton.contentDescription = if (connected) tr("Desconectar", "Disconnect") else tr("Reconectar", "Reconnect")
        }
        val address = Prefs.hostAddress(this)
        deviceText.text = selectedDeviceName(address)
            ?: if (address == null) tr("Elige tu Kobo en Ajustes", "Choose your Kobo in Settings") else address
    }

    private fun selectedDeviceName(address: String?): String? {
        if (address == null || !hasBtConnectPermission()) return null
        return (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bondedDevices
            ?.firstOrNull { it.address == address }?.let(::safeName)
    }

    private fun send(action: String) {
        if (!hasBtConnectPermission()) {
            requestRuntimePermissions()
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, HidRemoteService::class.java).setAction(action))
    }

    private fun requestRuntimePermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31 && !hasBtConnectPermission()) permissions += Manifest.permission.BLUETOOTH_CONNECT
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        if (permissions.isNotEmpty()) ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 100)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && hasBtConnectPermission()) {
            if (requestBluetoothEnableIfNeeded()) send(HidRemoteService.ACTION_START)
        }
    }

    private fun requestBluetoothEnableIfNeeded(
        connectAfterEnable: Boolean = false,
        allowRepeat: Boolean = false
    ): Boolean {
        if (!hasBtConnectPermission()) return false
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return false
        if (adapter.isEnabled) return true

        connectAfterBluetoothEnabled = connectAfterBluetoothEnabled || connectAfterEnable
        if (!bluetoothEnableRequestInFlight && (allowRepeat || !bluetoothEnablePromptAttempted)) {
            bluetoothEnableRequestInFlight = true
            bluetoothEnablePromptAttempted = true
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
        return false
    }

    private fun isBluetoothEnabled(): Boolean {
        if (!hasBtConnectPermission()) return false
        return (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled == true
    }

    private fun hasBtConnectPermission() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun safeName(device: BluetoothDevice): String = runCatching { device.name ?: device.address }.getOrDefault(device.address)

    private fun isEnglish(): Boolean = Prefs.language(this) == Prefs.LANG_EN

    private fun tr(es: String, en: String): String = Texts.tr(this, es, en)

    private fun friendlyCommand(command: RemoteCommand): String = when (command) {
        RemoteCommand.DPAD_UP, RemoteCommand.DPAD_LEFT -> tr("Página anterior", "Previous page")
        RemoteCommand.DPAD_DOWN, RemoteCommand.DPAD_RIGHT -> tr("Página siguiente", "Next page")
        RemoteCommand.ENTER -> tr("Seleccionar / OK", "Select / OK")
        RemoteCommand.BACK -> tr("Bloquear / desbloquear Kobo", "Lock / unlock Kobo")
        else -> command.label
    }

    private fun sectionLabel(value: String) = label(value, 19f, bold = true).apply {
        typeface = Typeface.create("serif", Typeface.BOLD)
        setPadding(dp(2), 0, 0, dp(12))
    }

    private fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun horizontal() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color(fgColor))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    private fun actionButton(value: String, secondary: Boolean = false, action: () -> Unit) = Button(this).apply {
        val filled = !secondary && !dark
        text = value
        isAllCaps = false
        setTextColor(color(if (filled) "#FFFFFF" else fgColor))
        background = if (filled) rounded("#000000", 14) else outlined(bgColor, fgColor, 2, 14)
        setOnClickListener { action() }
    }
    private fun divider() = View(this).apply { setBackgroundColor(color(lineColor)); layoutParams = matchHeight(dp(1)) }
    private fun outlined(fill: String, stroke: String, widthDp: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color(fill))
        setStroke(dp(widthDp), color(stroke))
    }
    private fun rounded(hex: String, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color(hex))
    }
    private fun ring(radiusDp: Int, widthDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(Color.TRANSPARENT)
        setStroke(dp(widthDp), color(fgColor))
    }
    private fun weighted(weight: Float, height: Int) = LinearLayout.LayoutParams(0, height, weight)
    private fun matchHeight(height: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height)
    private fun color(value: String) = Color.parseColor(value)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}
