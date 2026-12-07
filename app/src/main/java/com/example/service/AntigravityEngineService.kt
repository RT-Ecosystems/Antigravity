package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.bootstrap.LinuxBootstrapper
import com.example.client.AntigravityLocalClient
import com.example.model.AuthState
import com.example.model.EngineStatus
import com.example.model.LogLevel
import com.example.oauth.OAuthBridgeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Foreground Service that runs the official Google Antigravity Linux ARM64 server
 * inside an unrooted embedded `proot` environment bound exclusively to `127.0.0.1:<dynamicPort>`.
 */
class AntigravityEngineService : Service() {

    companion object {
        const val ACTION_START_ENGINE = "com.example.antigravity.action.START_ENGINE"
        const val ACTION_STOP_ENGINE = "com.example.antigravity.action.STOP_ENGINE"
        const val EXTRA_WORKSPACE_MIRROR_PATH = "extra_workspace_mirror_path"
        const val EXTRA_FORCE_BOOTSTRAP = "extra_force_bootstrap"

        private const val NOTIFICATION_CHANNEL_ID = "antigravity_engine_channel"
        private const val NOTIFICATION_ID = 4201
        private const val HEALTH_POLL_ATTEMPTS = 45
        private const val HEALTH_POLL_DELAY_MS = 400L

        fun createStartIntent(
            context: Context,
            workspaceMirrorPath: String? = null,
            forceBootstrap: Boolean = false
        ): Intent = Intent(context, AntigravityEngineService::class.java).apply {
            action = ACTION_START_ENGINE
            workspaceMirrorPath?.let { putExtra(EXTRA_WORKSPACE_MIRROR_PATH, it) }
            putExtra(EXTRA_FORCE_BOOTSTRAP, forceBootstrap)
        }

        fun createStopIntent(context: Context): Intent =
            Intent(context, AntigravityEngineService::class.java).apply {
                action = ACTION_STOP_ENGINE
            }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var bootstrapper: LinuxBootstrapper
    private val localClient = AntigravityLocalClient()

    @Volatile
    private var activeProcess: Process? = null
    private var lifecycleJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        bootstrapper = LinuxBootstrapper(applicationContext)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ENGINE -> {
                stopEngineAndService()
                return START_NOT_STICKY
            }

            ACTION_START_ENGINE, null -> {
                val workspacePath = intent?.getStringExtra(EXTRA_WORKSPACE_MIRROR_PATH)
                    ?: bootstrapper.workspaceMirrorDir.apply { mkdirs() }.absolutePath
                val forceBootstrap = intent?.getBooleanExtra(EXTRA_FORCE_BOOTSTRAP, false) ?: false

                promoteToForeground("Initializing ARM64 Linux engine…")
                startEngineLifecycle(workspacePath, forceBootstrap)
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun startEngineLifecycle(workspaceMirrorPath: String, forceBootstrap: Boolean) {
        lifecycleJob?.cancel()
        destroyActiveProcess()

        lifecycleJob = serviceScope.launch {
            try {
                val envStatus = bootstrapper.inspectEnvironment()
                if (forceBootstrap || !envStatus.isFullyBootstrapped) {
                    updateNotification("Bootstrapping ARM64 Linux rootfs…")
                    val bootstrapResult = bootstrapper.bootstrap(forceReinstall = forceBootstrap)
                    if (bootstrapResult.isFailure) {
                        val msg = bootstrapResult.exceptionOrNull()?.message ?: "Bootstrap failed"
                        EngineStateBus.updateStatus(EngineStatus.Error(msg))
                        updateNotification("Bootstrap failed: $msg")
                        return@launch
                    }
                } else {
                    bootstrapper.configureLinuxRootfsFiles()
                }

                val prootBinary = bootstrapper.resolveProotExecutable()
                if (prootBinary == null || !prootBinary.canExecute()) {
                    val errorMsg = "proot executable not found or not executable in ${bootstrapper.binDir.absolutePath}"
                    EngineStateBus.appendLog(LogLevel.STDERR, "Engine", errorMsg)
                    EngineStateBus.updateStatus(EngineStatus.Error(errorMsg))
                    updateNotification("Engine error: proot missing")
                    return@launch
                }

                val freePort = allocateLoopbackPort()
                val sessionToken = EngineStateBus.rotateSessionToken()

                EngineStateBus.updateStatus(
                    EngineStatus.Booting(
                        port = freePort,
                        detail = "Mounting rootfs & starting Antigravity on 127.0.0.1:$freePort"
                    )
                )
                updateNotification("Booting Antigravity server on :$freePort…")

                val command = buildProotCommand(
                    prootBinary = prootBinary,
                    rootfsDir = bootstrapper.rootfsDir,
                    filesDir = applicationContext.filesDir,
                    workspaceHostDir = File(workspaceMirrorPath).apply { mkdirs() },
                    port = freePort
                )

                EngineStateBus.appendLog(
                    LogLevel.SYSTEM,
                    "Engine",
                    "Exec: ${command.joinToString(" ")}"
                )

                val processBuilder = ProcessBuilder(command).apply {
                    directory(bootstrapper.linuxEnvDir)
                    environment().clear()
                    environment().putAll(
                        bootstrapper.buildProotEnvironment(
                            port = freePort,
                            sessionToken = sessionToken,
                            workspaceGuestPath = "/workspace"
                        )
                    )
                    redirectErrorStream(false)
                }

                val process = processBuilder.start()
                activeProcess = process

                // Stream stdout & stderr concurrently into StateFlow
                val stdoutJob = launch {
                    streamProcessPipe(
                        reader = BufferedReader(InputStreamReader(process.inputStream)),
                        level = LogLevel.STDOUT,
                        source = "antigravity",
                        activePort = freePort
                    )
                }

                val stderrJob = launch {
                    streamProcessPipe(
                        reader = BufferedReader(InputStreamReader(process.errorStream)),
                        level = LogLevel.STDERR,
                        source = "proot/stderr",
                        activePort = freePort
                    )
                }

                // Poll local server /health until ready or process exits
                val healthReadyJob = launch {
                    waitForLocalServerReady(process, freePort, sessionToken)
                }

                val exitCode = withContext(Dispatchers.IO) { process.waitFor() }
                healthReadyJob.cancel()
                stdoutJob.join()
                stderrJob.join()

                if (isActive && activeProcess === process) {
                    EngineStateBus.appendLog(
                        LogLevel.SYSTEM,
                        "Engine",
                        "Antigravity proot process exited with code $exitCode"
                    )
                    if (EngineStateBus.engineStatus.value !is EngineStatus.Stopped) {
                        val errorText = if (exitCode == 126 || exitCode == 13) {
                            "Exit $exitCode: Android SELinux blocked execve from app data directory. Bundle libproot.so in jniLibs/arm64-v8a."
                        } else {
                            "Antigravity server exited unexpectedly (code $exitCode). Inspect Engine Terminal Logs."
                        }
                        EngineStateBus.updateStatus(EngineStatus.Error(errorText))
                        updateNotification("Engine stopped (exit $exitCode)")
                    }
                }
            } catch (t: Throwable) {
                if (isActive) {
                    val msg = t.message ?: t.javaClass.simpleName
                    EngineStateBus.appendLog(LogLevel.STDERR, "Engine", "Launch exception: $msg")
                    EngineStateBus.updateStatus(EngineStatus.Error(msg))
                    updateNotification("Engine launch failed")
                }
            }
        }
    }

    /**
     * Constructs the unrooted ARM64 `proot` invocation with explicit bind mounts:
     * - `-b /dev`, `-b /proc`, `-b /sys` (kernel virtual filesystems)
     * - `-b <filesDir>` (app internal files directory)
     * - `-b <workspaceHostDir>:/workspace` (SAF-synced project folder)
     */
    private fun buildProotCommand(
        prootBinary: File,
        rootfsDir: File,
        filesDir: File,
        workspaceHostDir: File,
        port: Int
    ): List<String> = listOf(
        prootBinary.absolutePath,
        "--link2symlink",
        "-0",
        "-r", rootfsDir.absolutePath,
        "-b", "/dev",
        "-b", "/proc",
        "-b", "/sys",
        "-b", "${filesDir.absolutePath}:${filesDir.absolutePath}",
        "-b", "${workspaceHostDir.absolutePath}:/workspace",
        "-w", "/workspace",
        LinuxBootstrapper.SERVER_INSTALL_PATH_IN_ROOTFS,
        "--host", "127.0.0.1",
        "--port", port.toString(),
        "--workspace", "/workspace",
        "--no-browser"
    )

    private suspend fun streamProcessPipe(
        reader: BufferedReader,
        level: LogLevel,
        source: String,
        activePort: Int
    ) {
        reader.use { br ->
            var line: String?
            while (br.readLine().also { line = it } != null) {
                val text = line ?: continue
                EngineStateBus.appendLog(level, source, text)

                // Detect Google OAuth authorization URL emitted by the Antigravity server
                val detectedUrl = OAuthBridgeManager.extractValidOAuthUrl(text, activePort)
                if (detectedUrl != null) {
                    EngineStateBus.appendLog(
                        LogLevel.OAUTH,
                        "OAuthBridge",
                        "Detected Google OAuth URL -> handing off to Chrome Custom Tabs"
                    )
                    EngineStateBus.updateAuthState(AuthState.AwaitingBrowser(detectedUrl))
                    EngineStateBus.publishDetectedOAuthUrl(detectedUrl)
                }
            }
        }
    }

    private suspend fun waitForLocalServerReady(
        process: Process,
        port: Int,
        sessionToken: String
    ) {
        repeat(HEALTH_POLL_ATTEMPTS) {
            if (!process.isAlive) return
            val healthResult = localClient.checkHealth(port, sessionToken)
            if (healthResult.isSuccess) {
                val health = healthResult.getOrThrow()
                val versionLabel = health.version ?: "ARM64"
                EngineStateBus.updateStatus(
                    EngineStatus.Ready(
                        port = port,
                        pid = resolveProcessPid(process),
                        version = versionLabel
                    )
                )
                if (health.authenticated && !health.userEmail.isNullOrBlank()) {
                    EngineStateBus.updateAuthState(AuthState.SignedIn(email = health.userEmail))
                }
                EngineStateBus.appendLog(
                    LogLevel.SYSTEM,
                    "Engine",
                    "Antigravity ARM64 server ready on 127.0.0.1:$port (v$versionLabel)"
                )
                updateNotification("Running on 127.0.0.1:$port (ARM64)")
                return
            }
            delay(HEALTH_POLL_DELAY_MS)
        }
    }

    private fun allocateLoopbackPort(): Int {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { socket ->
            socket.reuseAddress = true
            return socket.localPort
        }
    }

    private fun resolveProcessPid(process: Process): Long? = try {
        val field = process.javaClass.getDeclaredField("pid")
        field.isAccessible = true
        (field.get(process) as? Int)?.toLong()
    } catch (_: Throwable) {
        null
    }

    private fun stopEngineAndService() {
        EngineStateBus.appendLog(LogLevel.SYSTEM, "Engine", "Stopping Antigravity ARM64 engine…")
        lifecycleJob?.cancel()
        destroyActiveProcess()
        EngineStateBus.clearSessionToken()
        EngineStateBus.publishDetectedOAuthUrl(null)
        EngineStateBus.updateStatus(EngineStatus.Stopped)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun destroyActiveProcess() {
        val proc = activeProcess
        activeProcess = null
        if (proc != null && proc.isAlive) {
            proc.destroy()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && proc.isAlive) {
                proc.destroyForcibly()
            }
        }
    }

    private fun promoteToForeground(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            createStopIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_title_running))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        destroyActiveProcess()
        serviceScope.cancel()
        super.onDestroy()
    }
}
